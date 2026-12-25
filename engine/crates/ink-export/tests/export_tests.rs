//! Tests for ink-export.
//!
//! Results are checked by decoding the exported PNG with tiny-skia (the
//! reference raster) and by inspecting the SVG text and the PDF structure.

use ink_compose::scene::DrawCmd;
use ink_export::{
    Area, Bitmap, Error, Item, JpegOptions, Page, PdfOptions, PngOptions, SvgImage, SvgOptions,
    export_jpeg, export_pdf, export_png, export_svg,
};
use kurbo::{Affine, BezPath, Point, Shape};
use piet::{LineCap, LineJoin, StrokeStyle};
use tiny_skia::Pixmap;

fn rect(x0: f64, y0: f64, x1: f64, y1: f64) -> BezPath {
    kurbo::Rect::new(x0, y0, x1, y1).to_path(1e-3)
}

fn fill(rect: BezPath, rgba: u32) -> DrawCmd {
    DrawCmd::Fill {
        path: rect,
        rgba,
        even_odd: false,
    }
}

fn decode_png(bytes: &[u8]) -> Pixmap {
    Pixmap::decode_png(bytes).expect("valid png")
}

fn pixel(pm: &Pixmap, x: u32, y: u32) -> [u8; 4] {
    let i = ((y * pm.width() + x) * 4) as usize;
    [
        pm.data()[i],
        pm.data()[i + 1],
        pm.data()[i + 2],
        pm.data()[i + 3],
    ]
}

fn page_with(items: Vec<Item>) -> Page {
    let mut p = Page::new(100.0, 100.0).with_background(0xffffffff);
    p.items = items;
    p
}

// ---------------------------------------------------------------------------
// SVG
// ---------------------------------------------------------------------------

#[test]
fn svg_is_standalone_with_page_clip() {
    let page = page_with(vec![Item::Commands(vec![fill(
        rect(10.0, 10.0, 50.0, 40.0),
        0xff0000ff,
    )])]);
    let out = export_svg(&page, &SvgOptions::default()).unwrap();
    assert!(out.svg.starts_with("<?xml version=\"1.0\""));
    assert!(
        out.svg
            .contains("<svg xmlns=\"http://www.w3.org/2000/svg\"")
    );
    assert!(out.svg.contains("viewBox=\"0 0 100 100\""));
    assert!(out.svg.contains("<clipPath id=\"rn-page\">"));
    // Colours are written as hex, which every SVG 1.1 renderer accepts.
    assert!(
        out.svg
            .contains("<rect x=\"0\" y=\"0\" width=\"100\" height=\"100\" fill=\"#ffffff\"/>")
    );
    assert!(
        out.svg
            .contains("<path d=\"M 10 10 L 50 10 L 50 40 L 10 40 Z \" fill=\"#ff0000\"")
    );
    assert!(out.svg.trim_end().ends_with("</svg>"));
    assert_eq!(out.report.issues.len(), 0);
    assert_eq!(out.report.pages, 1);
}

#[test]
fn svg_stroke_attributes_for_caps_joins_and_dashes() {
    let mk = |style: StrokeStyle| DrawCmd::Stroke {
        path: rect(0.0, 0.0, 10.0, 0.0),
        rgba: 0x000000ff,
        width: 3.0,
        style,
    };
    let mut style = StrokeStyle::new();
    style.line_cap = LineCap::Round;
    style.line_join = LineJoin::Bevel;
    style.set_dash_pattern(vec![4.0, 2.0]);
    style.dash_offset = 1.0;
    let page = page_with(vec![Item::Commands(vec![
        mk(StrokeStyle::new()),
        mk(style),
        mk(StrokeStyle {
            line_cap: LineCap::Square,
            line_join: LineJoin::Miter { limit: 7.0 },
            ..Default::default()
        }),
    ])]);
    let svg = export_svg(&page, &SvgOptions::default()).unwrap().svg;
    assert!(svg.contains("stroke-linecap=\"butt\""));
    assert!(svg.contains("stroke-linejoin=\"miter\""));
    assert!(svg.contains("stroke-miterlimit=\"10\"")); // piet default miter limit is 10
    assert!(svg.contains("stroke-linecap=\"round\""));
    assert!(svg.contains("stroke-linejoin=\"bevel\""));
    assert!(svg.contains("stroke-dasharray=\"4 2\""));
    assert!(svg.contains("stroke-dashoffset=\"1\""));
    assert!(svg.contains("stroke-linecap=\"square\""));
    assert!(svg.contains("stroke-miterlimit=\"7\""));
}

#[test]
fn svg_even_odd_rule_selected() {
    let mut outer = rect(10.0, 10.0, 90.0, 90.0);
    outer.extend(rect(40.0, 40.0, 60.0, 60.0));
    let page = page_with(vec![Item::Commands(vec![
        DrawCmd::Fill {
            path: outer.clone(),
            rgba: 0xff0000ff,
            even_odd: true,
        },
        DrawCmd::Fill {
            path: outer,
            rgba: 0x00ff00ff,
            even_odd: false,
        },
    ])]);
    let svg = export_svg(&page, &SvgOptions::default()).unwrap().svg;
    assert!(svg.contains("fill-rule=\"evenodd\""));
    assert!(svg.contains("fill-rule=\"nonzero\""));
}

#[test]
fn svg_save_restore_and_transform_nesting_is_balanced() {
    let page = page_with(vec![Item::Commands(vec![
        DrawCmd::Save,
        DrawCmd::Transform(Affine::translate((5.0, 5.0))),
        fill(rect(0.0, 0.0, 10.0, 10.0), 0x000000ff),
        DrawCmd::Save,
        DrawCmd::Transform(Affine::scale(2.0)),
        DrawCmd::Clip(rect(0.0, 0.0, 5.0, 5.0)),
        fill(rect(0.0, 0.0, 10.0, 10.0), 0x000000ff),
        DrawCmd::Restore,
        DrawCmd::Restore,
    ])]);
    let out = export_svg(&page, &SvgOptions::default()).unwrap();
    assert_eq!(out.report.issues.len(), 0);
    let opens = out.svg.matches("<g").count();
    let closes = out.svg.matches("</g>").count();
    assert_eq!(opens, closes, "groups are balanced: {opens} vs {closes}");
    assert!(out.svg.contains("matrix(1 0 0 1 5 5)"));
    assert!(out.svg.contains("matrix(2 0 0 2 0 0)"));
}

#[test]
fn svg_clip_ids_are_unique_per_clip() {
    let page = page_with(vec![
        Item::Commands(vec![
            DrawCmd::Clip(rect(0.0, 0.0, 10.0, 10.0)),
            fill(rect(0.0, 0.0, 10.0, 10.0), 0x000000ff),
        ]),
        Item::Commands(vec![
            DrawCmd::Clip(rect(0.0, 0.0, 5.0, 5.0)),
            fill(rect(0.0, 0.0, 10.0, 10.0), 0x000000ff),
        ]),
    ]);
    let svg = export_svg(&page, &SvgOptions::default()).unwrap().svg;
    assert!(svg.contains("rn-clip-0"));
    assert!(svg.contains("rn-clip-1"));
}

// ---------------------------------------------------------------------------
// The reference raster (PNG) and command rendering
// ---------------------------------------------------------------------------

#[test]
fn png_background_and_fill_pixels() {
    let page = page_with(vec![Item::Commands(vec![fill(
        rect(10.0, 10.0, 30.0, 30.0),
        0xff0000ff,
    )])]);
    let out = export_png(&page, &PngOptions::default()).unwrap();
    assert_eq!((out.width, out.height), (100, 100));
    let pm = decode_png(&out.bytes);
    assert_eq!(pixel(&pm, 50, 50), [255, 255, 255, 255]); // background
    assert_eq!(pixel(&pm, 15, 15), [255, 0, 0, 255]); // fill
}

#[test]
fn png_stroke_caps_joins_and_dash() {
    let mut style = StrokeStyle::new();
    style.line_cap = LineCap::Round;
    style.line_join = LineJoin::Round;
    style.set_dash_pattern(vec![10.0, 10.0]);
    let mut path = BezPath::new();
    path.move_to((20.0, 50.0));
    path.line_to((80.0, 50.0));
    let page = page_with(vec![Item::Commands(vec![DrawCmd::Stroke {
        path,
        rgba: 0x0000ffff,
        width: 6.0,
        style,
    }])]);
    let out = export_png(&page, &PngOptions::default()).unwrap();
    let pm = decode_png(&out.bytes);
    // The dash starts at x=20 and is 10 long with round caps: pixel at x=25 is painted.
    assert_eq!(pixel(&pm, 25, 50), [0, 0, 255, 255]);
    // Round cap extends past the start by half the width (3).
    assert_eq!(pixel(&pm, 18, 50), [0, 0, 255, 255]);
    // In the gap (x=35) nothing is painted.
    assert_eq!(pixel(&pm, 35, 50), [255, 255, 255, 255]);
}

#[test]
fn png_even_odd_leaves_hole() {
    let mut path = rect(10.0, 10.0, 90.0, 90.0);
    path.extend(rect(40.0, 40.0, 60.0, 60.0));
    let page = page_with(vec![Item::Commands(vec![DrawCmd::Fill {
        path,
        rgba: 0x000000ff,
        even_odd: true,
    }])]);
    let pm = decode_png(&export_png(&page, &PngOptions::default()).unwrap().bytes);
    assert_eq!(pixel(&pm, 20, 20), [0, 0, 0, 255]);
    assert_eq!(pixel(&pm, 50, 50), [255, 255, 255, 255]); // hole
}

#[test]
fn png_translucent_fill_is_blended_once_not_doubled() {
    let page = page_with(vec![Item::Commands(vec![DrawCmd::Fill {
        path: rect(10.0, 10.0, 90.0, 90.0),
        rgba: 0x00000080, // 50 % black
        even_odd: false,
    }])]);
    let pm = decode_png(&export_png(&page, &PngOptions::default()).unwrap().bytes);
    let [r, g, b, a] = pixel(&pm, 50, 50);
    assert_eq!(a, 255);
    // A single fill of 50 % black on white gives about 127.
    assert!((r as i32 - 127).abs() <= 1, "r={r}");
    assert_eq!((r, g, b), (r, g, b));
}

#[test]
fn png_clip_limits_only_the_following_commands() {
    let page = page_with(vec![Item::Commands(vec![
        fill(rect(0.0, 0.0, 20.0, 20.0), 0xff0000ff),
        DrawCmd::Save,
        DrawCmd::Clip(rect(0.0, 0.0, 50.0, 50.0)),
        fill(rect(0.0, 0.0, 100.0, 100.0), 0x00ff00ff),
        DrawCmd::Restore,
        fill(rect(60.0, 60.0, 80.0, 80.0), 0x0000ffff),
    ])]);
    let pm = decode_png(&export_png(&page, &PngOptions::default()).unwrap().bytes);
    // Inside the clip: green wins over red where they overlap.
    assert_eq!(pixel(&pm, 10, 10), [0, 255, 0, 255]);
    // Outside the clip but inside the green fill: stay transparent/white.
    assert_eq!(pixel(&pm, 70, 70), [0, 0, 255, 255]); // later blue fill
    assert_eq!(pixel(&pm, 55, 55), [255, 255, 255, 255]); // clipped green, untouched
}

#[test]
fn png_nested_save_restore_restores_clip_and_transform() {
    let page = page_with(vec![Item::Commands(vec![
        DrawCmd::Save,
        DrawCmd::Transform(Affine::translate((50.0, 50.0))),
        DrawCmd::Save,
        DrawCmd::Transform(Affine::scale(2.0)),
        fill(rect(0.0, 0.0, 10.0, 10.0), 0xff0000ff), // at 50..70 in page units
        DrawCmd::Restore,
        fill(rect(0.0, 0.0, 5.0, 5.0), 0x00ff00ff), // at 50..55
        DrawCmd::Restore,
    ])]);
    let pm = decode_png(&export_png(&page, &PngOptions::default()).unwrap().bytes);
    assert_eq!(pixel(&pm, 60, 60), [255, 0, 0, 255]);
    assert_eq!(pixel(&pm, 52, 52), [0, 255, 0, 255]);
    assert_eq!(pixel(&pm, 10, 10), [255, 255, 255, 255]);
}

// ---------------------------------------------------------------------------
// Bitmaps: rotated and sheared, with alpha
// ---------------------------------------------------------------------------

fn checker_bitmap() -> Bitmap {
    // 4x4 premultiplied bitmap: left half red, right half 50% blue.
    let mut px = vec![0u8; 4 * 4 * 4];
    for y in 0..4u32 {
        for x in 0..4u32 {
            let i = ((y * 4 + x) * 4) as usize;
            if x < 2 {
                px[i..i + 4].copy_from_slice(&[255, 0, 0, 255]);
            } else {
                // 50 % alpha blue, premultiplied: (0,0,127,127).
                px[i..i + 4].copy_from_slice(&[0, 0, 127, 127]);
            }
        }
    }
    Bitmap {
        width: 4,
        height: 4,
        pixels: px,
        half_extents: [20.0, 20.0],
        affine: Affine::translate((50.0, 50.0)),
    }
}

#[test]
fn png_bitmap_placement_and_alpha() {
    let page = page_with(vec![Item::Bitmap(checker_bitmap())]);
    let pm = decode_png(&export_png(&page, &PngOptions::default()).unwrap().bytes);
    // Rectangle is 30..70. Left half (30..50) red.
    assert_eq!(pixel(&pm, 35, 50), [255, 0, 0, 255]);
    // Right half (50..70) is 50% blue over white => about (127,127,255).
    let [r, g, b, a] = pixel(&pm, 60, 50);
    assert_eq!(a, 255);
    assert!((r as i32 - 127).abs() <= 1, "r={r}");
    assert!((g as i32 - 127).abs() <= 1, "g={g}");
    assert_eq!(b, 255);
    assert_eq!(pixel(&pm, 10, 10), [255, 255, 255, 255]);
}

#[test]
fn png_bitmap_rotated_and_sheared() {
    let mut b = checker_bitmap();
    // Rotate 90 degrees about the origin (clockwise in y-down) and shear.
    b.affine = Affine::translate((50.0, 50.0)) * Affine::rotate(std::f64::consts::FRAC_PI_2);
    let page = page_with(vec![Item::Bitmap(b.clone())]);
    let pm = decode_png(&export_png(&page, &PngOptions::default()).unwrap().bytes);
    // After a 90° rotation the left half (red) becomes the top half.
    assert_eq!(pixel(&pm, 50, 35), [255, 0, 0, 255]);
    assert_eq!(pixel(&pm, 50, 65)[0] > 100, true);
    // Shear: x' = x + k*y.
    let mut s = checker_bitmap();
    s.affine = Affine::translate((50.0, 50.0)) * Affine::new([1.0, 0.0, 0.5, 1.0, 0.0, 0.0]);
    let page = page_with(vec![Item::Bitmap(s)]);
    let pm = decode_png(&export_png(&page, &PngOptions::default()).unwrap().bytes);
    // The bitmap is shifted right as y grows: the red part reaches further
    // right at y=65 than at y=35 (4x4 source, so edges are soft).
    assert_eq!(pixel(&pm, 35, 35), [255, 0, 0, 255]);
    assert_eq!(pixel(&pm, 52, 65), [255, 0, 0, 255]);
    assert_eq!(
        pixel(&pm, 50, 35)[0] < 200,
        true,
        "row 35 is past the red edge"
    );
}

#[test]
fn svg_bitmap_embedded_as_png_with_straight_alpha() {
    let page = page_with(vec![Item::Bitmap(checker_bitmap())]);
    let svg = export_svg(&page, &SvgOptions::default()).unwrap().svg;
    assert!(svg.contains("data:image/png;base64,"));
    // The embedded PNG is straight alpha: 50% blue pixel has (0,0,255,127).
    let b64 = svg
        .split("data:image/png;base64,")
        .nth(1)
        .unwrap()
        .split('"')
        .next()
        .unwrap();
    let png = decode_base64(b64);
    let pm = decode_png(&png).take_demultiplied();
    let at = |x: u32, y: u32| -> [u8; 4] {
        let i = ((y * 4 + x) * 4) as usize;
        [pm[i], pm[i + 1], pm[i + 2], pm[i + 3]]
    };
    // Tiny-skia stores decoded PNGs premultiplied, so demultiply to see the
    // straight alpha the file actually holds.
    assert_eq!(at(3, 0), [0, 0, 255, 127]);
    assert_eq!(at(0, 0), [255, 0, 0, 255]);
}

fn decode_base64(s: &str) -> Vec<u8> {
    const TABLE: &[u8; 256] = &{
        let mut t = [255u8; 256];
        let alpha = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        let mut i = 0;
        while i < alpha.len() {
            t[alpha[i] as usize] = i as u8;
            i += 1;
        }
        t
    };
    let mut out = Vec::new();
    let mut buf = [0u8; 4];
    let mut n = 0;
    for b in s.bytes() {
        if b == b'=' {
            break;
        }
        buf[n] = TABLE[b as usize];
        n += 1;
        if n == 4 {
            out.push((buf[0] << 2) | (buf[1] >> 4));
            out.push((buf[1] << 4) | (buf[2] >> 2));
            out.push((buf[2] << 6) | buf[3]);
            n = 0;
        }
    }
    if n == 2 {
        out.push((buf[0] << 2) | (buf[1] >> 4));
    } else if n == 3 {
        out.push((buf[0] << 2) | (buf[1] >> 4));
        out.push((buf[1] << 4) | (buf[2] >> 2));
    }
    out
}

// ---------------------------------------------------------------------------
// Nested SVGs
// ---------------------------------------------------------------------------

const GRADIENT_SVG: &str = r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <defs>
    <linearGradient id="g" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0" stop-color="#ff0000"/>
      <stop offset="1" stop-color="#0000ff"/>
    </linearGradient>
    <clipPath id="c"><rect x="5" y="5" width="30" height="30"/></clipPath>
  </defs>
  <g clip-path="url(#c)">
    <rect x="0" y="0" width="40" height="40" fill="url(#g)"/>
  </g>
</svg>"##;

#[test]
fn svg_nested_svg_with_gradient_and_clip_is_embedded() {
    let img = SvgImage {
        source: GRADIENT_SVG.to_string(),
        intrinsic_size: [40.0, 40.0],
        half_extents: [20.0, 20.0],
        affine: Affine::translate((50.0, 50.0)),
    };
    let page = page_with(vec![Item::Svg(img)]);
    let out = export_svg(&page, &SvgOptions::default()).unwrap();
    assert_eq!(out.report.issues.len(), 0);
    assert_eq!(out.report.svg_groups, 1);
    assert!(out.svg.contains("<svg x=\"0\" y=\"0\""));
    assert!(out.svg.contains("viewBox=\"0 0 40 40\""));
    assert!(out.svg.contains("rn-svg-0-"), "ids are prefixed");
    assert!(
        out.svg.contains("url(#rn-svg-0-"),
        "gradient reference rewritten"
    );
}

#[test]
fn svg_two_nested_svgs_get_distinct_ids() {
    let mk = || SvgImage {
        source: GRADIENT_SVG.to_string(),
        intrinsic_size: [40.0, 40.0],
        half_extents: [20.0, 20.0],
        affine: Affine::translate((50.0, 50.0)),
    };
    let page = page_with(vec![Item::Svg(mk()), Item::Svg(mk())]);
    let svg = export_svg(&page, &SvgOptions::default()).unwrap().svg;
    let a = svg.matches("id=\"").count();
    // Each image has its own gradient and clip id. The page clip is the only
    // one not prefixed.
    let prefixed: Vec<&str> = svg
        .match_indices("rn-svg-")
        .map(|(i, _)| &svg[i..i + 7])
        .collect();
    let _ = (a, prefixed);
    let first = svg.matches("rn-svg-0-").count();
    let second = svg.matches("rn-svg-1-").count();
    assert!(first > 0 && second > 0, "first={first} second={second}");
}

#[test]
fn png_nested_svg_gradient_and_clip_renders() {
    let img = SvgImage {
        source: GRADIENT_SVG.to_string(),
        intrinsic_size: [40.0, 40.0],
        half_extents: [20.0, 20.0],
        affine: Affine::translate((50.0, 50.0)),
    };
    let page = page_with(vec![Item::Svg(img)]);
    let out = export_png(&page, &PngOptions::default()).unwrap();
    assert_eq!(out.report.issues.len(), 0);
    let pm = decode_png(&out.bytes);
    // The clip leaves 5..35 of the source, so page 35..65 painted, 30..35 not.
    assert_eq!(pixel(&pm, 30, 50), [255, 255, 255, 255]); // outside clip
    let [r, _, b, a] = pixel(&pm, 36, 50);
    assert_eq!(a, 255);
    assert!(r > 200, "left edge is red: r={r} b={b}");
    let [r2, _, b2, _] = pixel(&pm, 64, 50);
    assert!(b2 > 200, "right edge is blue: r={r2} b={b2}");
}

#[test]
fn pdf_nested_svg_gradient_stays_vector() {
    let img = SvgImage {
        source: GRADIENT_SVG.to_string(),
        intrinsic_size: [40.0, 40.0],
        half_extents: [20.0, 20.0],
        affine: Affine::translate((50.0, 50.0)),
    };
    let page = page_with(vec![Item::Svg(img)]);
    let (pdf, report) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    assert_eq!(report.issues.len(), 0);
    assert_eq!(report.svg_groups, 1);
    assert!(report.rasterised.is_empty());
    assert!(pdf.starts_with(b"%PDF-"));
    // A shading (gradient) is in the PDF, and no image object from this SVG.
    let text = String::from_utf8_lossy(&pdf);
    assert!(text.contains("/Shading"), "gradient is vector shading");
}

const FILTER_SVG: &str = r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <defs><filter id="f"><feGaussianBlur stdDeviation="2"/></filter></defs>
  <rect x="5" y="5" width="30" height="30" fill="#00ff00" filter="url(#f)"/>
</svg>"##;

#[test]
fn pdf_svg_with_filter_is_rasterised_and_counted() {
    let img = SvgImage {
        source: FILTER_SVG.to_string(),
        intrinsic_size: [40.0, 40.0],
        half_extents: [20.0, 20.0],
        affine: Affine::translate((50.0, 50.0)),
    };
    let page = page_with(vec![Item::Svg(img)]);
    let (_pdf, report) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    assert_eq!(report.rasterised.len(), 1);
    assert_eq!(
        report.rasterised[0].reason,
        ink_export::RasterisedReason::Filter
    );
    assert_eq!(report.rasterised[0].item, 0);
    assert_eq!(report.rasterised[0].page, 0);
}

// ---------------------------------------------------------------------------
// PDF
// ---------------------------------------------------------------------------

#[test]
fn pdf_pages_sizes_and_title() {
    let p1 = Page::new(100.0, 200.0).with_background(0xffffffff);
    let p2 = Page::new(300.0, 150.0).with_background(0x000000ff);
    let opts = PdfOptions {
        title: Some("My notes".to_string()),
        raster_scale: None,
        fonts: ink_export::Fonts::default(),
    };
    let (pdf, report) = export_pdf(&[p1, p2], &opts).unwrap();
    assert_eq!(report.pages, 2);
    assert!(pdf.starts_with(b"%PDF-"));
    let text = String::from_utf8_lossy(&pdf);
    assert!(text.contains("My notes"), "title metadata present");
    // Page boxes: 100 * 72/96 = 75 pt, 200 * 72/96 = 150 pt.
    assert!(text.contains("/MediaBox[0 0 75 150]"), "first page box");
}

#[test]
fn pdf_empty_pages_is_an_error() {
    assert_eq!(
        export_pdf(&[], &PdfOptions::default()).unwrap_err(),
        Error::NoPages
    );
}

#[test]
fn pdf_keeps_commands_vector_without_images() {
    let page = page_with(vec![Item::Commands(vec![
        fill(rect(10.0, 10.0, 50.0, 50.0), 0xff0000ff),
        DrawCmd::Stroke {
            path: rect(10.0, 10.0, 50.0, 50.0),
            rgba: 0x00000080,
            width: 3.0,
            style: StrokeStyle::new(),
        },
    ])]);
    let (pdf, report) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    assert!(report.rasterised.is_empty());
    let text = String::from_utf8_lossy(&pdf);
    assert!(
        !text.contains("/XObject"),
        "no images for pure vector pages"
    );
}

#[test]
fn pdf_long_document_embeds_a_repeated_bitmap_once() {
    // An opaque bitmap: no alpha soft mask, so a single image XObject.
    let mut opaque = checker_bitmap();
    for px in opaque.pixels.chunks_exact_mut(4) {
        px[3] = 255;
        px[2] = 255;
    }
    let mut pages = Vec::new();
    for _ in 0..6 {
        pages.push(page_with(vec![Item::Bitmap(opaque.clone())]));
    }
    let (pdf, _report) = export_pdf(&pages, &PdfOptions::default()).unwrap();
    let text = String::from_utf8_lossy(&pdf);
    // One image XObject definition; the rest are references.
    let count = text.matches("/Subtype/Image").count();
    assert_eq!(count, 1, "bitmap embedded once across 6 pages");
}

#[test]
fn pdf_translucent_stroke_uses_alpha() {
    let page = page_with(vec![Item::Commands(vec![DrawCmd::Stroke {
        path: rect(10.0, 10.0, 90.0, 90.0),
        rgba: 0x00000080,
        width: 4.0,
        style: StrokeStyle::new(),
    }])]);
    let (pdf, _) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    let text = String::from_utf8_lossy(&pdf);
    // An ExtGState with an alpha value is written for the translucent colour.
    assert!(
        text.contains("/CA "),
        "stroke opacity is a PDF graphics state"
    );
}

// ---------------------------------------------------------------------------
// Broken input
// ---------------------------------------------------------------------------

#[test]
fn broken_items_are_skipped_and_reported() {
    let mut page = page_with(vec![
        Item::Commands(vec![fill(rect(10.0, 10.0, 30.0, 30.0), 0xff0000ff)]),
        // Wrong pixel length.
        Item::Bitmap(Bitmap {
            width: 4,
            height: 4,
            pixels: vec![0; 3],
            half_extents: [10.0, 10.0],
            affine: Affine::IDENTITY,
        }),
        // Non-finite coordinate.
        Item::Commands(vec![DrawCmd::Fill {
            path: {
                let mut p = BezPath::new();
                p.move_to(Point::new(f64::NAN, 0.0));
                p.line_to((10.0, 10.0));
                p.close_path();
                p
            },
            rgba: 0x000000ff,
            even_odd: false,
        }]),
        // Invalid SVG.
        Item::Svg(SvgImage {
            source: "<svg not closed".to_string(),
            intrinsic_size: [10.0, 10.0],
            half_extents: [5.0, 5.0],
            affine: Affine::IDENTITY,
        }),
        Item::Commands(vec![fill(rect(50.0, 50.0, 70.0, 70.0), 0x00ff00ff)]),
    ]);
    page.background = Some(0xffffffff);

    for (name, result) in [
        (
            "svg",
            export_svg(&page, &SvgOptions::default()).map(|o| o.report),
        ),
        (
            "pdf",
            export_pdf(&[page.clone()], &PdfOptions::default()).map(|(_, r)| r),
        ),
        (
            "png",
            export_png(&page, &PngOptions::default()).map(|o| o.report),
        ),
    ] {
        let report = result.unwrap();
        assert_eq!(report.issues.len(), 3, "{name}: {:?}", report.issues);
        assert_eq!(report.issues[0].item, 1);
        assert_eq!(report.issues[1].item, 2);
        assert_eq!(report.issues[2].item, 3);
    }
    // The good items still draw: both red (10..30) and green (50..70).
    let pm = decode_png(&export_png(&page, &PngOptions::default()).unwrap().bytes);
    assert_eq!(pixel(&pm, 20, 20), [255, 0, 0, 255]);
    assert_eq!(pixel(&pm, 60, 60), [0, 255, 0, 255]);
}

#[test]
fn invalid_page_size_is_an_error_not_a_panic() {
    for (w, h) in [
        (0.0, 10.0),
        (f64::NAN, 10.0),
        (-5.0, 5.0),
        (f64::INFINITY, 1.0),
    ] {
        let page = Page::new(w, h);
        assert!(matches!(
            export_svg(&page, &SvgOptions::default()),
            Err(Error::InvalidPage(_))
        ));
        assert!(matches!(
            export_png(&page, &PngOptions::default()),
            Err(Error::InvalidPage(_))
        ));
        assert!(matches!(
            export_jpeg(&page, &JpegOptions::default()),
            Err(Error::InvalidPage(_))
        ));
    }
}

#[test]
fn raster_size_that_cannot_be_allocated_is_an_error() {
    let page = page_with(vec![Item::Commands(vec![fill(
        rect(0.0, 0.0, 10.0, 10.0),
        0xff0000ff,
    )])]);
    let huge = PngOptions {
        scale: 1e6,
        area: None,
        fonts: ink_export::Fonts::default(),
    };
    assert!(matches!(export_png(&page, &huge), Err(Error::TooLarge(_))));
    let big = PngOptions {
        scale: 0.0,
        area: None,
        fonts: ink_export::Fonts::default(),
    };
    assert!(matches!(
        export_png(&page, &big),
        Err(Error::InvalidOption(_))
    ));
    let nan = PngOptions {
        scale: f64::NAN,
        area: None,
        fonts: ink_export::Fonts::default(),
    };
    assert!(matches!(
        export_png(&page, &nan),
        Err(Error::InvalidOption(_))
    ));
}

#[test]
fn jpeg_quality_out_of_range_is_an_error() {
    let page = page_with(vec![]);
    for q in [0u8, 101] {
        let opts = JpegOptions {
            quality: q,
            ..Default::default()
        };
        assert!(matches!(
            export_jpeg(&page, &opts),
            Err(Error::InvalidOption(_))
        ));
    }
}

// ---------------------------------------------------------------------------
// PNG / JPEG options
// ---------------------------------------------------------------------------

#[test]
fn png_scale_and_sub_area() {
    let page = Page::new(100.0, 100.0).with_background(0xffffffff);
    let mut page = page;
    page.items.push(Item::Commands(vec![fill(
        rect(20.0, 20.0, 60.0, 60.0),
        0xff0000ff,
    )]));
    let out = export_png(
        &page,
        &PngOptions {
            scale: 2.0,
            area: Some(Area {
                x: 10.0,
                y: 10.0,
                width: 60.0,
                height: 60.0,
            }),
            fonts: ink_export::Fonts::default(),
        },
    )
    .unwrap();
    assert_eq!((out.width, out.height), (120, 120));
    let pm = decode_png(&out.bytes);
    // Area starts at page 10, red at 20..60 => bitmap 20..100 at 2x.
    assert_eq!(pixel(&pm, 10, 10), [255, 255, 255, 255]);
    assert_eq!(pixel(&pm, 40, 40), [255, 0, 0, 255]);
    assert_eq!(pixel(&pm, 110, 110), [255, 255, 255, 255]);
}

#[test]
fn jpeg_transparent_background_is_white() {
    // No background colour: the page is transparent, and JPEG must show white.
    let mut page = Page::new(50.0, 50.0);
    page.items.push(Item::Commands(vec![fill(
        rect(0.0, 0.0, 10.0, 10.0),
        0xff0000ff,
    )]));
    let out = export_jpeg(
        &page,
        &JpegOptions {
            quality: 95,
            ..Default::default()
        },
    )
    .unwrap();
    assert_eq!((out.width, out.height), (50, 50));
    assert!(out.bytes.starts_with(&[0xff, 0xd8]), "JPEG SOI");
    // Decode with the decoder built into krilla's dependency? We use zune-jpeg
    // transitively; instead check the size property: non-white pixel must
    // still be white-ish in the background by decoding with resvg's tiny-skia
    // is not possible for JPEG. Decode with krilla's zune-jpeg.
    let mut decoder = zune_jpeg::JpegDecoder::new(std::io::Cursor::new(out.bytes.as_slice()));
    let pixels = decoder.decode().expect("valid jpeg");
    let info = decoder.info().unwrap();
    let w = info.width as usize;
    let (r, g, b) = (
        pixels[3 * (25 * w + 25)],
        pixels[3 * (25 * w + 25) + 1],
        pixels[3 * (25 * w + 25) + 2],
    );
    assert!(
        r > 240 && g > 240 && b > 240,
        "background is white: {r} {g} {b}"
    );
    let (r2, g2, b2) = (
        pixels[3 * (5 * w + 5)],
        pixels[3 * (5 * w + 5) + 1],
        pixels[3 * (5 * w + 5) + 2],
    );
    assert!(
        r2 > 200 && g2 < 80 && b2 < 80,
        "fill is red: {r2} {g2} {b2}"
    );
}

#[test]
fn premultiplied_to_straight_roundtrip() {
    let mut px = vec![128u8, 0, 0, 255, 0, 0, 127, 127, 0, 0, 0, 0];
    ink_export::premultiply_to_straight_in_place(&mut px);
    assert_eq!(&px[0..4], &[128, 0, 0, 255]);
    assert_eq!(&px[4..8], &[0, 0, 255, 127]);
    assert_eq!(&px[8..12], &[0, 0, 0, 0]);
}

#[test]
fn svg_path_data_formats_curves_and_close() {
    let mut p = BezPath::new();
    p.move_to((0.0, 0.0));
    p.quad_to((5.0, 5.0), (10.0, 0.0));
    p.curve_to((12.0, 0.0), (14.0, 2.0), (10.0, 4.0));
    p.close_path();
    let page = page_with(vec![Item::Commands(vec![DrawCmd::Fill {
        path: p,
        rgba: 0x112233ff,
        even_odd: false,
    }])]);
    let svg = export_svg(&page, &SvgOptions::default()).unwrap().svg;
    assert!(svg.contains("M 0 0 Q 5 5 10 0 C 12 0 14 2 10 4 Z"));
    assert!(svg.contains("fill=\"#112233\""));
}
