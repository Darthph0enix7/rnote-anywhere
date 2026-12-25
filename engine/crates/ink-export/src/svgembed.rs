//! Nested SVG images.
//!
//! An SVG image from the document is parsed once with `usvg`, then
//!  * written back out as a standalone SVG document with every id renamed, for
//!    the SVG writer to embed,
//!  * walked into PDF paths, gradients, clips, blend groups and images, or
//!  * rasterised with `resvg` for the PDF when the PDF path cannot represent
//!    it, and for PNG and JPEG always.
//!
//! usvg resolves gradients, clips, masks, patterns, `use` and text (to outlines
//! when a font covers the glyphs), so both outputs see the same geometry.

use usvg::Tree;

use crate::{RasterisedReason, SvgImage};

/// The size and RGBA8 pixels of a rasterised SVG image, or why it failed.
type RasterResult = std::result::Result<(u32, u32, Vec<u8>), String>;

/// A parsed SVG image, ready to be emitted.
pub(crate) struct PreparedSvg {
    pub(crate) tree: Tree,
    /// Descriptions of `<text>` nodes none of whose glyphs were resolved with
    /// the supplied fonts. Those glyphs are not drawn in any format.
    pub(crate) missing_text: Vec<String>,
    /// Rasterised form, computed at most once per prepared image.
    raster: std::cell::OnceCell<RasterResult>,
}

impl PreparedSvg {
    /// The source's own size, the rectangle its coordinates span.
    pub(crate) fn size(&self) -> (f64, f64) {
        let s = self.tree.size();
        (s.width() as f64, s.height() as f64)
    }

    /// A report line for dropped text, or `None` when all text resolved.
    pub(crate) fn text_issue(&self) -> Option<String> {
        if self.missing_text.is_empty() {
            None
        } else {
            Some(format!(
                "SVG text not drawn, no supplied font covers it: {}",
                self.missing_text.join(", ")
            ))
        }
    }
}

/// Parses an SVG image with the given font files.
///
/// A root `<svg>` without a view box and without a size gets the intrinsic
/// size and a matching view box, so the image sizes itself the way upstream's
/// `VectorImage` does. Every font in `fonts` is available to `<text>`; text
/// no font covers is listed in [`PreparedSvg::missing_text`].
pub(crate) fn prepare(
    svg: &SvgImage,
    fonts: &crate::Fonts,
) -> std::result::Result<PreparedSvg, String> {
    svg.check()?;
    let cleaned = normalise(&svg.source, svg.intrinsic_size)?;
    let options = fonts.options();
    let tree = Tree::from_data(cleaned.as_bytes(), &options).map_err(|e| e.to_string())?;
    let mut missing_text = Vec::new();
    find_missing_text(tree.root(), &mut missing_text);
    // usvg removes a text element entirely when no font covers it, so compare
    // against the source: every visible `<text>` that produced no node is
    // reported by its id (or "an unnamed text").
    let texts_in_tree = count_text_nodes(tree.root());
    if texts_in_tree < count_source_texts(&cleaned) {
        let ids = source_text_ids(&cleaned, &tree);
        let still_missing = count_source_texts(&cleaned) - texts_in_tree;
        if missing_text.is_empty() {
            for id in ids.into_iter().take(still_missing) {
                missing_text.push(id);
            }
        }
    }
    Ok(PreparedSvg {
        tree,
        missing_text,
        raster: std::cell::OnceCell::new(),
    })
}

fn count_text_nodes(group: &usvg::Group) -> usize {
    let mut n = 0;
    for node in group.children() {
        match node {
            usvg::Node::Group(g) => n += count_text_nodes(g),
            usvg::Node::Text(t) => n += 1 + count_text_nodes(t.flattened()),
            _ => {}
        }
    }
    n
}

/// Counts the `<text>` elements in an SVG source that could produce a node:
/// visible, and not inside `defs`, `clipPath`, `mask`, `pattern`, `symbol`,
/// `marker` or a `display="none"` ancestor.
fn count_source_texts(source: &str) -> usize {
    let Ok(doc) = usvg::roxmltree::Document::parse(source) else {
        return 0;
    };
    fn walk(node: usvg::roxmltree::Node, n: &mut usize) {
        for child in node.children() {
            if !child.is_element() {
                continue;
            }
            let tag = child.tag_name().name();
            match tag {
                "defs" | "clipPath" | "mask" | "pattern" | "symbol" | "marker" => continue,
                _ => {}
            }
            let hidden = child
                .attribute("display")
                .is_some_and(|d| d.trim() == "none")
                || child
                    .attribute("style")
                    .is_some_and(|s| s.contains("display:none") || s.contains("display: none"));
            if hidden {
                continue;
            }
            if tag == "text" {
                *n += 1;
            } else {
                walk(child, n);
            }
        }
    }
    let mut n = 0;
    walk(doc.root(), &mut n);
    n
}

/// Descriptions of the `<text>` elements in the source, by id when set.
fn source_text_ids(source: &str, _tree: &usvg::Tree) -> Vec<String> {
    let Ok(doc) = usvg::roxmltree::Document::parse(source) else {
        return Vec::new();
    };
    let mut ids = Vec::new();
    fn walk(node: usvg::roxmltree::Node, ids: &mut Vec<String>) {
        for child in node.children() {
            if !child.is_element() {
                continue;
            }
            let tag = child.tag_name().name();
            match tag {
                "defs" | "clipPath" | "mask" | "pattern" | "symbol" | "marker" => continue,
                "text" => {
                    let id = child.attribute("id").unwrap_or("");
                    ids.push(if id.is_empty() {
                        "an unnamed text".to_string()
                    } else {
                        format!("text \"{id}\"")
                    });
                }
                _ => walk(child, ids),
            }
        }
    }
    walk(doc.root(), &mut ids);
    ids
}

/// Collects the text nodes usvg could not resolve to outlines.
fn find_missing_text(group: &usvg::Group, out: &mut Vec<String>) {
    for node in group.children() {
        match node {
            usvg::Node::Group(g) => find_missing_text(g, out),
            usvg::Node::Text(t) => {
                if t.layouted().is_empty() {
                    let id = t.id();
                    out.push(if id.is_empty() {
                        "an unnamed text".to_string()
                    } else {
                        format!("text \"{id}\"")
                    });
                } else {
                    find_missing_text(t.flattened(), out);
                }
            }
            _ => {}
        }
    }
}

/// Fills in the size and view box a root `<svg>` may be missing.
fn normalise(source: &str, intrinsic_size: [f64; 2]) -> std::result::Result<String, String> {
    let doc = usvg::roxmltree::Document::parse(source).map_err(|e| e.to_string())?;
    let root = doc.root_element();
    if root.tag_name().name() != "svg" {
        return Err("SVG image does not have an <svg> root".to_string());
    }
    let has_view_box = root.attribute("viewBox").is_some();
    let width = root.attribute("width");
    let height = root.attribute("height");
    if has_view_box || (width.is_some() && height.is_some()) {
        return Ok(source.to_string());
    }
    let [iw, ih] = intrinsic_size;
    if !(iw > 0.0 && ih > 0.0) {
        return Err("SVG image has no size and no intrinsic size".to_string());
    }
    let open_end = source
        .find('>')
        .ok_or_else(|| "SVG root tag is not closed".to_string())?;
    // The attributes go right after the tag name `<svg`.
    let body = &source[..open_end];
    let name_end = body
        .find(|c: char| c.is_ascii_whitespace())
        .filter(|i| *i >= 4)
        .unwrap_or(open_end);
    let mut insert = String::new();
    if width.is_none() {
        insert.push_str(&format!(" width=\"{}\"", crate::export::num(iw)));
    }
    if height.is_none() {
        insert.push_str(&format!(" height=\"{}\"", crate::export::num(ih)));
    }
    insert.push_str(&format!(
        " viewBox=\"0 0 {} {}\"",
        crate::export::num(iw),
        crate::export::num(ih)
    ));
    let mut out = String::with_capacity(source.len() + insert.len());
    out.push_str(&source[..name_end]);
    out.push_str(&insert);
    out.push_str(&source[name_end..]);
    Ok(out)
}

/// Writes the image as a standalone SVG document with every id inside it
/// prefixed by `prefix`, including the references to those ids. The result is
/// embedded as a nested `<svg>` (the root `<svg>` element stays the root
/// element of the fragment).
pub(crate) fn xml(prepared: &PreparedSvg, prefix: &str) -> String {
    let text = prepared.tree.to_string(&usvg::WriteOptions::default());
    prefix_references(&text, prefix)
}

/// Renames every `id="x"` to `id="prefix-x"` and every reference that names
/// one of those ids — `url(#x)`, `href="#x"`, `xlink:href="#x"`, in attributes
/// and inside `style="..."` declarations (after CSS unescaping) — so that
/// two SVG images on one page cannot clash.
///
/// The ids usvg generates are plain words (`linearGradient1`, `clip_path2`,
/// …). A reference is only rewritten when it names an id that was actually
/// declared in this document, so a `url(#…)` pointing to something else is
/// left alone. The value is written back XML-escaped as it was read.
fn prefix_references(text: &str, prefix: &str) -> String {
    let ids = declared_ids(text);
    if ids.is_empty() {
        return text.to_string();
    }
    let rename = |old: &str| -> String { format!("{prefix}-{old}") };
    let mut out = String::with_capacity(text.len() + 64);
    let bytes = text.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        // An attribute value: `name="value"`.
        if bytes[i] == b'='
            && i + 1 < bytes.len()
            && (bytes[i + 1] == b'"' || bytes[i + 1] == b'\'')
        {
            let quote = bytes[i + 1];
            let start = i + 2;
            let end = match text[start..].find(quote as char) {
                Some(e) => start + e,
                None => text.len(),
            };
            let value = &text[start..end];
            let trimmed_len = out.trim_end().len();
            let name_start = out[..trimmed_len]
                .rfind(|c: char| c.is_ascii_whitespace() || c == '<')
                .map(|p| p + 1)
                .unwrap_or(0);
            let name = out[name_start..trimmed_len].to_string();
            out.push('=');
            out.push(quote as char);
            out.push_str(&rewrite_value(&name, value, &ids, &rename));
            out.push(quote as char);
            i = end + 1;
            continue;
        }
        let ch = text[i..].chars().next().unwrap_or('\0');
        out.push(ch);
        i += ch.len_utf8();
    }
    out
}

/// All distinct ids declared by `id="..."` attributes in a document.
fn declared_ids(text: &str) -> Vec<String> {
    let mut ids: Vec<String> = Vec::new();
    let bytes = text.as_bytes();
    let needle = b"id=\"";
    let mut i = 0usize;
    while i + needle.len() < bytes.len() {
        if &bytes[i..i + needle.len()] == needle && (i == 0 || bytes[i - 1].is_ascii_whitespace()) {
            let start = i + needle.len();
            if let Some(end) = text[start..].find('"') {
                let id = &text[start..start + end];
                if !id.is_empty() && !ids.iter().any(|x| x == id) {
                    ids.push(id.to_string());
                }
                i = start + end;
                continue;
            }
        }
        i += 1;
    }
    ids
}

/// Rewrites one attribute value: the `id` attribute itself, and every
/// reference in `url(#x)`, `href`, `xlink:href` and `style` values.
fn rewrite_value(
    name: &str,
    value: &str,
    ids: &[String],
    rename: &impl Fn(&str) -> String,
) -> String {
    if name == "id" {
        if ids.iter().any(|id| id == value) {
            return rename(value);
        }
        return value.to_string();
    }
    if name == "style" {
        // CSS escapes: `\23` is `#`. Only the reference forms are rewritten.
        let unescaped = crate::export::xml_unescape_refs(value);
        let rewritten = rewrite_css_refs(&unescaped, ids, rename);
        return crate::export::xml_escape_attr_refs(&rewritten);
    }
    let mut out = value.to_string();
    for id in ids {
        let new = rename(id);
        out = out.replace(&format!("url(#{id})"), &format!("url(#{new})"));
        if (name == "href" || name == "xlink:href") && out == format!("#{id}") {
            out = format!("#{new}");
        }
    }
    out
}

/// Rewrites `url(#x)` references in a CSS declaration list (the value of a
/// `style` attribute), leaving other declarations alone.
fn rewrite_css_refs(css: &str, ids: &[String], rename: &impl Fn(&str) -> String) -> String {
    let mut out = css.to_string();
    for id in ids {
        let new = rename(id);
        out = out.replace(&format!("url(#{id})"), &format!("url(#{new})"));
        out = out.replace(&format!("url(\"#{id}\")"), &format!("url(\"#{new}\")"));
        out = out.replace(&format!("url('#{id}')"), &format!("url('#{new}')"));
    }
    out
}

/// Returns the reason the PDF path cannot draw this image as vector content,
/// or `None` when it can.
///
/// Blend modes, isolation and group opacity are drawn as PDF transparency
/// groups (krilla's `push_blend_mode`, `push_isolated` and `push_opacity`).
/// Filters, masks and patterns have no krilla equivalent and are rasterised.
/// Embedded GIF and WebP bitmaps are decoded to pixels for the PDF (see
/// [`decode_gif`] and [`decode_webp`]); bytes that do not decode make the
/// item fail with an issue rather than the export.
pub(crate) fn unrepresentable(prepared: &PreparedSvg) -> Option<RasterisedReason> {
    fn walk(
        group: &usvg::Group,
        find: &mut dyn FnMut(&usvg::Node) -> Option<RasterisedReason>,
    ) -> Option<RasterisedReason> {
        if !group.filters().is_empty() {
            return Some(RasterisedReason::Filter);
        }
        if group.mask().is_some() {
            return Some(RasterisedReason::Mask);
        }
        for node in group.children() {
            if let Some(r) = find(node) {
                return Some(r);
            }
            let nested: Option<RasterisedReason> = match node {
                usvg::Node::Group(g) => walk(g, find),
                usvg::Node::Text(t) => walk(t.flattened(), find),
                usvg::Node::Path(p) => {
                    let pat = |paint: Option<&usvg::Paint>| {
                        matches!(paint, Some(usvg::Paint::Pattern(_)))
                    };
                    if pat(p.fill().map(|f| f.paint())) || pat(p.stroke().map(|s| s.paint())) {
                        Some(RasterisedReason::Pattern)
                    } else {
                        None
                    }
                }
                usvg::Node::Image(_) => None,
            };
            if nested.is_some() {
                return nested;
            }
        }
        None
    }
    walk(prepared.tree.root(), &mut |_| None)
}

/// Decodes the first frame of a GIF to straight-alpha RGBA8 pixels.
pub(crate) fn decode_gif(data: &[u8]) -> RasterResult {
    let mut options = gif::DecodeOptions::new();
    options.set_color_output(gif::ColorOutput::RGBA);
    let mut decoder = options
        .read_info(std::io::Cursor::new(data))
        .map_err(|e| format!("embedded GIF did not decode: {e}"))?;
    let frame = decoder
        .read_next_frame()
        .map_err(|e| format!("embedded GIF did not decode: {e}"))?
        .ok_or_else(|| "embedded GIF is empty".to_string())?;
    let (w, h) = (u32::from(frame.width), u32::from(frame.height));
    let need = w as usize * h as usize * 4;
    if frame.buffer.len() < need || w == 0 || h == 0 {
        return Err("embedded GIF frame is malformed".to_string());
    }
    Ok((w, h, frame.buffer[..need].to_vec()))
}

/// Decodes the first frame of a WebP to straight-alpha RGBA8 pixels.
pub(crate) fn decode_webp(data: &[u8]) -> RasterResult {
    let mut decoder = image_webp::WebPDecoder::new(std::io::Cursor::new(data))
        .map_err(|e| format!("embedded WebP did not decode: {e}"))?;
    let (w, h) = decoder.dimensions();
    let size = decoder
        .output_buffer_size()
        .ok_or_else(|| "embedded WebP is too large".to_string())?;
    let pixels = w as usize * h as usize;
    if w == 0 || h == 0 || (size != pixels * 3 && size != pixels * 4) {
        return Err("embedded WebP has an invalid size".to_string());
    }
    let mut buf = vec![0u8; size];
    decoder
        .read_image(&mut buf)
        .map_err(|e| format!("embedded WebP did not decode: {e}"))?;
    let rgba = if decoder.has_alpha() {
        buf
    } else {
        let mut out = Vec::with_capacity(w as usize * h as usize * 4);
        for px in buf.chunks_exact(3) {
            out.extend_from_slice(&[px[0], px[1], px[2], 255]);
        }
        out
    };
    Ok((w, h, rgba))
}

/// Rasterises the prepared image at `scale` pixels per unit of its size.
/// The result is cached in `prepared`.
pub(crate) fn rasterise(prepared: &PreparedSvg, scale: f64) -> RasterResult {
    let result = prepared
        .raster
        .get_or_init(|| rasterise_uncached(prepared, scale));
    result.clone()
}

fn rasterise_uncached(prepared: &PreparedSvg, scale: f64) -> RasterResult {
    if !scale.is_finite() || scale <= 0.0 {
        return Err("SVG raster scale is not positive".to_string());
    }
    let size = prepared.tree.size();
    let wf = (size.width() as f64 * scale).ceil().max(1.0);
    let hf = (size.height() as f64 * scale).ceil().max(1.0);
    const MAX_PIXELS: f64 = (1u32 << 30) as f64;
    if wf * hf > MAX_PIXELS || wf > u32::MAX as f64 || hf > u32::MAX as f64 {
        return Err("SVG image is too large to rasterise".to_string());
    }
    let mut pixmap = tiny_skia::Pixmap::new(wf as u32, hf as u32)
        .ok_or_else(|| "SVG image could not be allocated for rasterising".to_string())?;
    resvg::render(
        &prepared.tree,
        tiny_skia::Transform::from_scale(scale as f32, scale as f32),
        &mut pixmap.as_mut(),
    );
    Ok((pixmap.width(), pixmap.height(), pixmap.data().to_vec()))
}
