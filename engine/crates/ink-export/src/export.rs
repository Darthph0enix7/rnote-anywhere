//! Shared pieces of the exporters: number and colour formatting, the report,
//! and page validation.

use crate::model::Page;
use crate::{Error, Result};

/// Document units are 96 per inch, PDF points are 72 per inch.
pub(crate) const POINTS_PER_UNIT: f64 = 72.0 / 96.0;

/// Formats a number for SVG or PDF: short and never `NaN`.
pub(crate) fn num(v: f64) -> String {
    if !v.is_finite() {
        return "0".to_string();
    }
    let rounded = (v * 1e6).round() / 1e6;
    let s = format!("{rounded}");
    if let Some(stripped) = s.strip_suffix(".0") {
        stripped.to_string()
    } else {
        s
    }
}

/// A CSS colour with straight alpha, as `rgba(r,g,b,a)`. SVG 1.1 renderers
/// (librsvg, older browsers) do not know `rgba()`, so a colour with alpha 1
/// is written as `#rrggbb` and any other as `#rrggbbaa`.
pub(crate) fn css_rgba(rgba: u32) -> String {
    let r = (rgba >> 24) & 0xff;
    let g = (rgba >> 16) & 0xff;
    let b = (rgba >> 8) & 0xff;
    let a = rgba & 0xff;
    if a == 0xff {
        format!("#{r:02x}{g:02x}{b:02x}")
    } else {
        format!("#{r:02x}{g:02x}{b:02x}{a:02x}")
    }
}

/// An affine in SVG notation. kurbo's coefficients are already in SVG's
/// `matrix(a b c d e f)` order: x' = a x + c y + e, y' = b x + d y + f.
pub(crate) fn matrix(a: kurbo::Affine) -> String {
    let [a, b, c, d, e, f] = a.as_coeffs();
    format!(
        "matrix({} {} {} {} {} {})",
        num(a),
        num(b),
        num(c),
        num(d),
        num(e),
        num(f)
    )
}

/// A bitmap as a PNG data URI with straight alpha.
pub(crate) fn png_data_uri(bitmap: &crate::Bitmap) -> std::result::Result<String, String> {
    let png = png_bytes(bitmap)?;
    Ok(format!("data:image/png;base64,{}", base64(&png)))
}

/// Encodes a premultiplied RGBA bitmap as a straight-alpha PNG.
pub(crate) fn png_bytes(bitmap: &crate::Bitmap) -> std::result::Result<Vec<u8>, String> {
    bitmap.check()?;
    let straight = crate::premul_to_straight(&bitmap.pixels);
    let mut out = Vec::new();
    {
        let mut encoder = png::Encoder::new(&mut out, bitmap.width, bitmap.height);
        encoder.set_color(png::ColorType::Rgba);
        encoder.set_depth(png::BitDepth::Eight);
        let mut writer = encoder.write_header().map_err(|e| e.to_string())?;
        writer
            .write_image_data(&straight)
            .map_err(|e| e.to_string())?;
        writer.finish().map_err(|e| e.to_string())?;
    }
    Ok(out)
}

/// Standard base64 with padding.
pub(crate) fn base64(data: &[u8]) -> String {
    const ALPHABET: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(data.len().div_ceil(3) * 4);
    for chunk in data.chunks(3) {
        let b0 = chunk[0] as u32;
        let b1 = *chunk.get(1).unwrap_or(&0) as u32;
        let b2 = *chunk.get(2).unwrap_or(&0) as u32;
        let n = (b0 << 16) | (b1 << 8) | b2;
        out.push(ALPHABET[((n >> 18) & 63) as usize] as char);
        out.push(ALPHABET[((n >> 12) & 63) as usize] as char);
        out.push(if chunk.len() > 1 {
            ALPHABET[((n >> 6) & 63) as usize] as char
        } else {
            '='
        });
        out.push(if chunk.len() > 2 {
            ALPHABET[(n & 63) as usize] as char
        } else {
            '='
        });
    }
    out
}

/// Undoes the XML character entities in an attribute value read from a
/// document written by usvg, and CSS escapes as browsers read them in a
/// `style` attribute (`\23 ` is `#`).
pub(crate) fn xml_unescape_refs(value: &str) -> String {
    let mut out = String::with_capacity(value.len());
    let mut chars = value.chars().peekable();
    while let Some(c) = chars.next() {
        match c {
            '\\' => match chars.peek().copied() {
                Some(h) if h.is_ascii_hexdigit() => {
                    let mut hex = String::new();
                    while hex.len() < 6 && chars.peek().is_some_and(|h| h.is_ascii_hexdigit()) {
                        hex.push(chars.next().unwrap_or('0'));
                    }
                    if chars.peek().is_some_and(|c| c.is_whitespace()) {
                        chars.next();
                    }
                    if let Some(ch) = u32::from_str_radix(&hex, 16).ok().and_then(char::from_u32) {
                        out.push(ch);
                    }
                }
                Some(n) => {
                    chars.next();
                    if n != '\n' {
                        out.push(n);
                    }
                }
                None => {}
            },
            '&' => {
                let tail: String = chars.clone().take(8).collect();
                let decoded = [
                    ("amp;", '&'),
                    ("lt;", '<'),
                    ("gt;", '>'),
                    ("quot;", '"'),
                    ("apos;", '\''),
                ]
                .into_iter()
                .find(|(name, _)| tail.starts_with(name));
                match decoded {
                    Some((name, ch)) => {
                        out.push(ch);
                        for _ in 0..name.len() {
                            chars.next();
                        }
                    }
                    None => out.push('&'),
                }
            }
            _ => out.push(c),
        }
    }
    out
}

/// XML-escapes an attribute value the way usvg's writer does.
pub(crate) fn xml_escape_attr_refs(value: &str) -> String {
    let mut out = String::with_capacity(value.len());
    for c in value.chars() {
        match c {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            _ => out.push(c),
        }
    }
    out
}

/// A fingerprint of a bitmap's content, for counting distinct embedded
/// images. Two bitmaps with the same pixels and size are one image. A hash
/// collision only miscounts; it never changes the output.
pub(crate) fn bitmap_key(bitmap: &crate::Bitmap) -> (u32, u32, u64) {
    use std::hash::{Hash, Hasher};
    let mut h = std::collections::hash_map::DefaultHasher::new();
    bitmap.width.hash(&mut h);
    bitmap.height.hash(&mut h);
    bitmap.pixels.hash(&mut h);
    (bitmap.width, bitmap.height, h.finish())
}

/// What a single item did, for the reports. Every exporter records every
/// item of the page exactly once:
///  * `Drawn`: drawn as vector content (or an SVG image counted in
///    `svg_groups`, or a bitmap that was embedded);
///  * `Rasterised`: drawn as a bitmap; listed in `rasterised`;
///  * `Skipped`: not drawn; listed in `issues`;
///  * `Partial`: drawn, but part of it was dropped (for example SVG text no
///    font covers); listed in `issues`.
pub(crate) enum ItemOutcome {
    Drawn,
    Rasterised(crate::RasterisedReason),
    Skipped(String),
    Partial(String),
}

/// Applies an item's outcome to a one-page report (SVG, PNG, JPEG).
pub(crate) fn apply_outcome(report: &mut crate::ExportReport, item: usize, outcome: ItemOutcome) {
    match outcome {
        ItemOutcome::Drawn => {}
        ItemOutcome::Rasterised(reason) => {
            report.rasterised.push(crate::Rasterised {
                item,
                page: 0,
                reason,
            });
        }
        ItemOutcome::Skipped(reason) | ItemOutcome::Partial(reason) => {
            report.issues.push(crate::ExportIssue { item, reason });
        }
    }
}

/// Orders the issues of one page by item index, keeping the order of
/// several remarks on the same item. Validation happens before drawing, so
/// without this an item's draw-time issue would come after later items'
/// validation issues.
pub(crate) fn sort_issues(issues: &mut [crate::ExportIssue]) {
    issues.sort_by_key(|i| i.item);
}

/// Rejects a page that cannot be exported at all. A broken item is not an
/// error: it is skipped and reported.
pub(crate) fn check_page(page: &Page) -> Result<()> {
    if !page.width.is_finite() || !page.height.is_finite() {
        return Err(Error::InvalidPage("page size is not finite".to_string()));
    }
    if page.width <= 0.0 || page.height <= 0.0 {
        return Err(Error::InvalidPage(format!(
            "page size {}x{} is not positive",
            page.width, page.height
        )));
    }
    Ok(())
}
