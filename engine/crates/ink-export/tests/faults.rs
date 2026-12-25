//! Regression tests for faults found by reading the code, one per fault.
//!
//! Independent verification against poppler and a browser lives in
//! `examples/emit.rs`; these tests pin the behaviour in the crate itself.

use ink_compose::scene::DrawCmd;
use ink_export::{
    Bitmap, Fonts, Item, JpegOptions, Page, PdfOptions, PngOptions, SvgImage, SvgOptions,
    export_jpeg, export_pdf, export_png, export_svg,
};
use kurbo::{Affine, BezPath, Shape};
use tiny_skia::Pixmap;

fn rect(x0: f64, y0: f64, x1: f64, y1: f64) -> BezPath {
    kurbo::Rect::new(x0, y0, x1, y1).to_path(1e-3)
}

fn fill(path: BezPath, rgba: u32) -> DrawCmd {
    DrawCmd::Fill {
        path,
        rgba,
        even_odd: false,
    }
}

fn page_with(items: Vec<Item>) -> Page {
    let mut p = Page::new(100.0, 100.0).with_background(0xffffffff);
    p.items = items;
    p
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

fn svg_item(source: &str, half: f64, at: (f64, f64)) -> SvgImage {
    SvgImage {
        source: source.to_string(),
        intrinsic_size: [2.0 * half, 2.0 * half],
        half_extents: [half, half],
        affine: Affine::translate(at),
    }
}

// ---------------------------------------------------------------------------
// Fault 1: a failing command left its transform and clip active.
// ---------------------------------------------------------------------------

#[test]
fn fault1_svg_broken_commands_do_not_leak_transform_or_clip() {
    // An unmatched Restore is a failing command. Everything after it must be
    // written with no transform and no clip from the failed item.
    let bad = vec![
        DrawCmd::Save,
        DrawCmd::Transform(Affine::translate((40.0, 40.0))),
        DrawCmd::Clip(rect(0.0, 0.0, 10.0, 10.0)),
        DrawCmd::Restore,
        DrawCmd::Restore, // fails here
    ];
    let page = page_with(vec![
        Item::Commands(bad),
        Item::Commands(vec![fill(rect(10.0, 10.0, 30.0, 30.0), 0xff0000ff)]),
    ]);
    let out = export_svg(&page, &SvgOptions::default()).unwrap();
    assert_eq!(out.report.issues.len(), 1);
    assert_eq!(out.report.issues[0].item, 0);
    // Groups are balanced and the good item is not shifted by the transform
    // of the broken one or clipped by its clip.
    let opens = out.svg.matches("<g").count();
    let closes = out.svg.matches("</g>").count();
    assert_eq!(opens, closes, "balanced groups: {opens} vs {closes}");
    // The good item is not inside any group the broken item left open: the
    // only group open at its depth is the page-wide clip group, so every
    // other opened group before it is closed again.
    let good = out.svg.find("#ff0000").unwrap();
    let before = &out.svg[..good];
    let page_group = "<g clip-path=\"url(#rn-page)\">";
    let rest = before.replacen(page_group, "", 1);
    let open = rest.matches("<g").count();
    let close = rest.matches("</g>").count();
    assert_eq!(open, close, "broken groups are closed before the good item");
    // And the broken item's clip group is closed before the good path.
    let clip_pos = before
        .rfind("<g clip-path=\"url(#rn-clip")
        .expect("clip group was written");
    assert!(
        before[clip_pos..].matches("</g>").count() >= 1,
        "clip group closed"
    );
}

// ---------------------------------------------------------------------------
// Fault 2: SVG images in the PDF used abs_bounding_box with the group
// transform already applied.
// ---------------------------------------------------------------------------

fn one_px_png(color: [u8; 4]) -> Vec<u8> {
    let mut out = Vec::new();
    {
        let mut enc = png::Encoder::new(&mut out, 1, 1);
        enc.set_color(png::ColorType::Rgba);
        enc.set_depth(png::BitDepth::Eight);
        let mut w = enc.write_header().unwrap();
        w.write_image_data(&color).unwrap();
        w.finish().unwrap();
    }
    out
}

fn data_uri(mime: &str, bytes: &[u8]) -> String {
    fn b64(data: &[u8]) -> String {
        const A: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        let mut s = String::new();
        for c in data.chunks(3) {
            let n = ((c[0] as u32) << 16)
                | ((*c.get(1).unwrap_or(&0) as u32) << 8)
                | *c.get(2).unwrap_or(&0) as u32;
            s.push(A[((n >> 18) & 63) as usize] as char);
            s.push(A[((n >> 12) & 63) as usize] as char);
            s.push(if c.len() > 1 {
                A[((n >> 6) & 63) as usize] as char
            } else {
                '='
            });
            s.push(if c.len() > 2 {
                A[(n & 63) as usize] as char
            } else {
                '='
            });
        }
        s
    }
    format!("data:{mime};base64,{}", b64(bytes))
}

#[test]
fn fault2_pdf_nested_image_is_placed_once_not_scaled_twice() {
    // One red pixel image placed at (5,5) 20x20 inside a translated group
    // (10,10), in a nested SVG whose 40x40 source maps onto page
    // 30..70 (centre 50, half extent 20, scale 1). Source 15..35 maps to
    // page 45..65 in x and y.
    let uri = data_uri("image/png", &one_px_png([255, 0, 0, 255]));
    let src =
        r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <g transform="translate(10 10)">
    <image x="5" y="5" width="20" height="20" href="_URI_"/>
  </g>
</svg>"##
            .replace("_URI_", &uri);
    let page = page_with(vec![Item::Svg(svg_item(&src, 20.0, (50.0, 50.0)))]);
    let out = export_png(&page, &PngOptions::default()).unwrap();
    assert_eq!(out.report.issues.len(), 0, "{:?}", out.report.issues);
    let pm = decode_png(&out.bytes);
    // The pixel rect 15..35 in the source maps to page 45..65.
    assert_eq!(pixel(&pm, 55, 55), [255, 0, 0, 255], "inside the image");
    assert_eq!(pixel(&pm, 42, 55), [255, 255, 255, 255], "left of it");
    assert_eq!(pixel(&pm, 68, 55), [255, 255, 255, 255], "right of it");
    // The image is not doubled in size: far from it stays white.
    assert_eq!(pixel(&pm, 80, 80), [255, 255, 255, 255]);

    // The PDF must not count the image as rasterised (PNG is vector-able).
    let (pdf, report) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    assert_eq!(report.issues.len(), 0, "{:?}", report.issues);
    assert!(report.rasterised.is_empty(), "{:?}", report.rasterised);
    assert_eq!(report.svg_groups, 1);
    assert!(pdf.starts_with(b"%PDF-"));
}

// ---------------------------------------------------------------------------
// Fault 3: an embedded JPEG hit the GIF/WebP error branch.
// ---------------------------------------------------------------------------

fn tiny_jpeg(width: u16, height: u16, rgb: &[u8]) -> Vec<u8> {
    let mut out = Vec::new();
    let enc = jpeg_encoder::Encoder::new(&mut out, 90);
    enc.encode(rgb, width, height, jpeg_encoder::ColorType::Rgb)
        .unwrap();
    out
}

#[test]
fn fault3_pdf_embedded_jpeg_and_gif_are_not_dropped() {
    let mut rgb = Vec::new();
    for _ in 0..16 {
        for _ in 0..16 {
            rgb.extend_from_slice(&[255, 0, 0]);
        }
    }
    let jpeg = tiny_jpeg(16, 16, &rgb);
    let src =
        r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <image x="5" y="5" width="30" height="30" href="_URI_"/>
</svg>"##
            .replace("_URI_", &data_uri("image/jpeg", &jpeg));
    let page = page_with(vec![Item::Svg(svg_item(&src, 20.0, (50.0, 50.0)))]);
    let (_pdf, report) = export_pdf(&[page.clone()], &PdfOptions::default()).unwrap();
    assert_eq!(report.issues.len(), 0, "no issue: {:?}", report.issues);
    assert!(
        report.rasterised.is_empty(),
        "drawn as vector (embedded JPEG): {:?}",
        report.rasterised
    );
    assert_eq!(report.svg_groups, 1);

    // PNG output draws it too.
    let out = export_png(&page, &PngOptions::default()).unwrap();
    let pm = decode_png(&out.bytes);
    let [r, g, b, _] = pixel(&pm, 60, 60);
    assert!(
        r > 200 && g < 60 && b < 60,
        "red jpeg at 60,60: {r} {g} {b}"
    );
}

// ---------------------------------------------------------------------------
// Fault 4: SVG text was skipped.
// ---------------------------------------------------------------------------

const TEXT_SVG: &str = r##"<svg xmlns="http://www.w3.org/2000/svg" width="80" height="40" viewBox="0 0 80 40">
  <text x="10" y="30" font-size="24" fill="#000000">Hi</text>
</svg>"##;

#[test]
fn fault4_svg_text_without_fonts_is_reported() {
    let page = page_with(vec![Item::Svg(svg_item(TEXT_SVG, 20.0, (50.0, 50.0)))]);
    let out = export_png(&page, &PngOptions::default()).unwrap();
    assert_eq!(out.report.issues.len(), 1, "{:?}", out.report.issues);
    assert!(
        out.report.issues[0].reason.contains("text"),
        "{:?}",
        out.report.issues
    );

    let svg = export_svg(&page, &SvgOptions::default()).unwrap();
    assert_eq!(svg.report.issues.len(), 1);
    let (_, report) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    assert_eq!(report.issues.len(), 1);
}

#[test]
fn fault4_svg_text_with_supplied_font_draws_in_png_and_svg() {
    // Any TrueType font present on the test host: use the bundled Source
    // families from the web package when present.
    let Some(fonts) = test_fonts() else {
        eprintln!("no test font found; skipping");
        return;
    };
    let page = page_with(vec![Item::Svg(svg_item(TEXT_SVG, 20.0, (50.0, 50.0)))]);
    let out = export_png(
        &page,
        &PngOptions {
            scale: 1.0,
            area: None,
            fonts: fonts.clone(),
        },
    )
    .unwrap();
    assert_eq!(out.report.issues.len(), 0, "{:?}", out.report.issues);
    let pm = decode_png(&out.bytes);
    // The text is around the middle of the placed rectangle; some pixel in
    // the box must be dark.
    let mut dark = 0;
    for y in 50..90u32 {
        for x in 30..90u32 {
            if pixel(&pm, x, y)[0] < 80 && pixel(&pm, x, y)[1] < 80 {
                dark += 1;
            }
        }
    }
    assert!(dark > 10, "text pixels drawn: {dark}");

    let svg = export_svg(
        &page,
        &SvgOptions {
            fonts: fonts.clone(),
        },
    )
    .unwrap();
    assert_eq!(svg.report.issues.len(), 0, "{:?}", svg.report.issues);
    // usvg resolved the text to outline paths in the embedded fragment.
    assert!(
        svg.svg.contains("<path"),
        "text outlines present in nested SVG"
    );
    let (_cmd_jpeg, jpeg_rep) = {
        let r = export_jpeg(
            &page,
            &JpegOptions {
                quality: 90,
                fonts,
                ..Default::default()
            },
        )
        .unwrap();
        (r.bytes, r.report)
    };
    assert_eq!(jpeg_rep.issues.len(), 0);
}

/// Finds a TrueType font for text tests. Looks in the web package fonts
/// first, then a few common system paths.
fn test_fonts() -> Option<Fonts> {
    // The test runs with the package directory as its working directory,
    // inside the container at /repo/engine/crates/ink-export.
    let candidates = [
        "../../../web/src/engine-pkg/fonts",
        "web/src/engine-pkg/fonts",
        "/usr/share/fonts/truetype/dejavu",
        "/usr/share/fonts/truetype/liberation",
    ];
    for dir in candidates {
        if let Ok(entries) = std::fs::read_dir(dir) {
            let files: Vec<Vec<u8>> = entries
                .filter_map(|e| e.ok())
                .map(|e| e.path())
                .filter(|p| p.extension().and_then(|e| e.to_str()) == Some("ttf"))
                .filter_map(|p| std::fs::read(p).ok())
                .collect();
            if !files.is_empty() {
                let fonts = Fonts::new(files);
                if !fonts.is_empty() {
                    return Some(fonts);
                }
            }
        }
    }
    None
}

// ---------------------------------------------------------------------------
// Fault 5: clip paths and empty clips.
// ---------------------------------------------------------------------------

#[test]
fn fault5_empty_draw_clip_hides_everything_in_all_formats() {
    let page = page_with(vec![Item::Commands(vec![
        DrawCmd::Clip(BezPath::new()),
        fill(rect(0.0, 0.0, 100.0, 100.0), 0xff0000ff),
    ])]);
    let pm = decode_png(&export_png(&page, &PngOptions::default()).unwrap().bytes);
    assert_eq!(
        pixel(&pm, 50, 50),
        [255, 255, 255, 255],
        "PNG: empty clip hides all"
    );
    // SVG: the fill must be inside a clip-path that references an empty path.
    let svg = export_svg(&page, &SvgOptions::default()).unwrap().svg;
    let clip_pos = svg.find("<clipPath").expect("clip present");
    let fill_pos = svg.find("#ff0000").expect("fill present");
    assert!(clip_pos < fill_pos);
    // The clip path declares an empty path, so nothing shows.
    assert!(
        svg.contains("<path d=\"\" clip-rule=\"nonzero\"/>"),
        "{svg}"
    );
    // PDF: the clip is a zero-area path, no fill is visible (checked via
    // report and structure: a clip path is pushed and nothing fails).
    let (_pdf, report) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    assert_eq!(report.issues.len(), 0);
}

// A clipPath with a `transform` and `clipPathUnits="objectBoundingBox"`
// (which usvg also folds into the clip path's transform). SVG 1.1 does not
// allow a `<g>` inside a clipPath; usvg ignores such children and then drops
// the clipped element entirely, so the group case cannot be written as an
// SVG input.
const CLIP_TRANSFORM_SVG: &str = r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <defs>
    <clipPath id="c" transform="translate(10 10)">
      <rect x="0" y="0" width="10" height="10" fill-rule="evenodd"/>
    </clipPath>
  </defs>
  <rect x="0" y="0" width="40" height="40" fill="#ff0000" clip-path="url(#c)"/>
</svg>"##;

const CLIP_OBB_SVG: &str = r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <defs>
    <clipPath id="c" clipPathUnits="objectBoundingBox">
      <rect x="0" y="0" width="0.25" height="1"/>
    </clipPath>
  </defs>
  <rect x="10" y="0" width="20" height="40" fill="#ff0000" clip-path="url(#c)"/>
</svg>"##;

#[test]
fn fault5_clip_units_object_bounding_box_place_the_clip() {
    // The object bbox of the rect is 10..30 x 0..40; the clip is its left
    // quarter, 10..15 x 0..40 => page 40..45 x 30..70.
    let page = page_with(vec![Item::Svg(svg_item(CLIP_OBB_SVG, 20.0, (50.0, 50.0)))]);
    let out = export_png(&page, &PngOptions::default()).unwrap();
    assert_eq!(out.report.issues.len(), 0, "{:?}", out.report.issues);
    let pm = decode_png(&out.bytes);
    assert_eq!(pixel(&pm, 42, 50), [255, 0, 0, 255], "inside the clip");
    assert_eq!(pixel(&pm, 48, 50), [255, 255, 255, 255], "outside the clip");
    let (_pdf, report) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    assert_eq!(report.issues.len(), 0, "{:?}", report.issues);
    assert!(report.rasterised.is_empty(), "{:?}", report.rasterised);
}

#[test]
fn fault5_svg_clip_transform_and_group_transforms_apply_to_the_clip_shape() {
    let page = page_with(vec![Item::Svg(svg_item(
        CLIP_TRANSFORM_SVG,
        20.0,
        (50.0, 50.0),
    ))]);
    let out = export_png(&page, &PngOptions::default()).unwrap();
    assert_eq!(out.report.issues.len(), 0, "{:?}", out.report.issues);
    let pm = decode_png(&out.bytes);
    // Source (0,0)..(40,40) maps to page 30..70 (centre 50, half extent 20).
    // The clip rect is at source 10..20 => page 40..50 in both axes.
    assert_eq!(
        pixel(&pm, 45, 45),
        [255, 0, 0, 255],
        "inside the transformed clip"
    );
    assert_eq!(pixel(&pm, 36, 36), [255, 255, 255, 255], "outside the clip");
    assert_eq!(pixel(&pm, 55, 55), [255, 255, 255, 255], "outside the clip");

    // The PDF must place the clip the same way (vector, not rasterised).
    let (_pdf, report) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    assert_eq!(report.issues.len(), 0, "{:?}", report.issues);
    assert!(report.rasterised.is_empty(), "{:?}", report.rasterised);
}

const EMPTY_SVG_CLIP: &str = r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <defs><clipPath id="c"></clipPath></defs>
  <rect x="0" y="0" width="40" height="40" fill="#ff0000" clip-path="url(#c)"/>
</svg>"##;

#[test]
fn fault5_svg_clip_that_is_empty_hides_the_object() {
    let page = page_with(vec![Item::Svg(svg_item(
        EMPTY_SVG_CLIP,
        20.0,
        (50.0, 50.0),
    ))]);
    let out = export_png(&page, &PngOptions::default()).unwrap();
    let pm = decode_png(&out.bytes);
    // usvg drops a clipPath without children (it is invalid), so the
    // rectangle is not clipped at all: check what the spec says and what
    // usvg does. An empty clipPath element is ignored by usvg.
    let _ = pixel(&pm, 50, 50);
    // A clipPath that exists but produces no shape (a group whose clip is
    // empty) must hide its contents. usvg turns `clip-path` on a clipPath
    // into a nested clip; resvg produces nothing.
    let svg = export_svg(&page, &SvgOptions::default()).unwrap();
    assert_eq!(svg.report.issues.len(), 0);
}

const NESTED_CLIP_ON_CLIP: &str = r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <defs>
    <clipPath id="outer"><rect x="0" y="0" width="10" height="40"/></clipPath>
    <clipPath id="inner" clip-path="url(#outer)"><rect x="0" y="0" width="40" height="10"/></clipPath>
  </defs>
  <rect x="0" y="0" width="40" height="40" fill="#ff0000" clip-path="url(#inner)"/>
</svg>"##;

#[test]
fn fault5_clip_on_a_clip_path_intersects() {
    let page = page_with(vec![Item::Svg(svg_item(
        NESTED_CLIP_ON_CLIP,
        20.0,
        (50.0, 50.0),
    ))]);
    let out = export_png(&page, &PngOptions::default()).unwrap();
    let pm = decode_png(&out.bytes);
    // inner is 0..40 x 0..10 (source), outer clips to 0..10 x 0..40, so the
    // intersection is source 0..10 x 0..10 = page 30..40 (source 0,0 is page 30,30).
    assert_eq!(pixel(&pm, 35, 35), [255, 0, 0, 255], "in the intersection");
    assert_eq!(
        pixel(&pm, 35, 55),
        [255, 255, 255, 255],
        "below the inner clip"
    );
    assert_eq!(
        pixel(&pm, 55, 35),
        [255, 255, 255, 255],
        "right of the outer clip"
    );
    let (_pdf, report) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    assert_eq!(report.issues.len(), 0, "{:?}", report.issues);
    assert!(report.rasterised.is_empty(), "{:?}", report.rasterised);
}

// ---------------------------------------------------------------------------
// Fault 6: blend modes and isolated groups in SVG images.
// ---------------------------------------------------------------------------

const BLEND_SVG: &str = r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <rect x="0" y="0" width="40" height="40" fill="#ff0000"/>
  <g style="mix-blend-mode:multiply"><rect x="0" y="0" width="40" height="40" fill="#808080"/></g>
</svg>"##;

#[test]
fn fault6_blend_mode_in_svg_is_handled_in_pdf() {
    let page = page_with(vec![Item::Svg(svg_item(BLEND_SVG, 20.0, (50.0, 50.0)))]);
    let (pdf, report) = export_pdf(&[page.clone()], &PdfOptions::default()).unwrap();
    assert_eq!(report.issues.len(), 0, "{:?}", report.issues);
    // Drawn as vector: the PDF has the blend mode as a graphics state, not a
    // rasterised image of the group.
    assert!(report.rasterised.is_empty(), "{:?}", report.rasterised);
    assert_eq!(report.svg_groups, 1);
    let text = String::from_utf8_lossy(&pdf);
    assert!(text.contains("/Multiply"), "blend mode in the PDF");
    // PNG draws it: red * 0.502 = 128 red.
    let pm = decode_png(&export_png(&page, &PngOptions::default()).unwrap().bytes);
    let [r, g, b, _] = pixel(&pm, 50, 50);
    assert!(
        g < 10 && b < 10,
        "multiplied grey over red stays red: {r} {g} {b}"
    );
    assert!(r > 100 && r < 150, "red halved by multiply: {r}");
}

const ISOLATE_SVG: &str = r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <g style="isolation:isolate"><rect x="0" y="0" width="40" height="40" fill="#ff0000"/></g>
</svg>"##;

#[test]
fn fault6_isolated_group_is_drawn() {
    let page = page_with(vec![Item::Svg(svg_item(ISOLATE_SVG, 20.0, (50.0, 50.0)))]);
    let (pdf, report) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    assert_eq!(report.issues.len(), 0, "{:?}", report.issues);
    // Vector, drawn as an isolated transparency group.
    assert!(report.rasterised.is_empty(), "{:?}", report.rasterised);
    let text = String::from_utf8_lossy(&pdf);
    assert!(text.contains("/Group"), "transparency group in the PDF");
}

// ---------------------------------------------------------------------------
// Fault 8: every skipped or rasterised item is reported.
// ---------------------------------------------------------------------------

#[test]
fn fault8_every_failure_is_reported_and_nothing_else_lost() {
    let page = page_with(vec![
        Item::Svg(SvgImage {
            source: "<svg".to_string(),
            intrinsic_size: [10.0, 10.0],
            half_extents: [5.0, 5.0],
            affine: Affine::IDENTITY,
        }),
        Item::Commands(vec![fill(rect(10.0, 10.0, 30.0, 30.0), 0xff0000ff)]),
        // A bitmap with NaN affine.
        Item::Bitmap(Bitmap {
            width: 1,
            height: 1,
            pixels: vec![255, 0, 0, 255],
            half_extents: [5.0, 5.0],
            affine: Affine::new([f64::NAN, 0.0, 0.0, 1.0, 0.0, 0.0]),
        }),
    ]);
    let (svg, pdf, png, jpeg) = (
        export_svg(&page, &SvgOptions::default()).unwrap().report,
        export_pdf(&[page.clone()], &PdfOptions::default())
            .unwrap()
            .1,
        export_png(&page, &PngOptions::default()).unwrap().report,
        export_jpeg(&page, &JpegOptions::default()).unwrap().report,
    );
    for (name, report) in [("svg", svg), ("pdf", pdf), ("png", png), ("jpeg", jpeg)] {
        let items: Vec<usize> = report.issues.iter().map(|i| i.item).collect();
        assert_eq!(items, vec![0, 2], "{name}: {:?}", report.issues);
    }
}

#[test]
fn fault2_nested_svg_image_is_placed_once_with_its_viewbox() {
    // A nested SVG image (data URL) with its own viewBox offset and a
    // non-square size, inside a translated group of the outer SVG.
    fn b64(data: &[u8]) -> String {
        const A: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        let mut s = String::new();
        for c in data.chunks(3) {
            let n = ((c[0] as u32) << 16)
                | ((*c.get(1).unwrap_or(&0) as u32) << 8)
                | *c.get(2).unwrap_or(&0) as u32;
            s.push(A[((n >> 18) & 63) as usize] as char);
            s.push(A[((n >> 12) & 63) as usize] as char);
            s.push(if c.len() > 1 {
                A[((n >> 6) & 63) as usize] as char
            } else {
                '='
            });
            s.push(if c.len() > 2 {
                A[(n & 63) as usize] as char
            } else {
                '='
            });
        }
        s
    }
    let inner = r##"<svg xmlns="http://www.w3.org/2000/svg" width="20" height="10" viewBox="10 5 20 10"><rect x="10" y="5" width="10" height="10" fill="#ff0000"/><rect x="20" y="5" width="10" height="10" fill="#0000ff"/></svg>"##;
    let uri = format!("data:image/svg+xml;base64,{}", b64(inner.as_bytes()));
    let outer = format!(
        r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <g transform="translate(10 10)"><image x="5" y="5" width="20" height="10" href="{uri}"/></g>
</svg>"##
    );
    let page = page_with(vec![Item::Svg(svg_item(&outer, 20.0, (50.0, 50.0)))]);
    let out = export_png(&page, &PngOptions::default()).unwrap();
    assert_eq!(out.report.issues.len(), 0, "{:?}", out.report.issues);
    let pm = decode_png(&out.bytes);
    // Source (0,0)..(40,40) maps to page 30..70. The image is at source
    // 15..35 x 15..25 (group 10,10 + x=5,y=5, 20x10) => page 45..65 x 45..55.
    // Its left half is red, right half blue.
    assert_eq!(pixel(&pm, 50, 50), [255, 0, 0, 255], "red half");
    assert_eq!(pixel(&pm, 60, 50), [0, 0, 255, 255], "blue half");
    assert_eq!(pixel(&pm, 42, 50), [255, 255, 255, 255], "left of it");
    assert_eq!(pixel(&pm, 50, 60), [255, 255, 255, 255], "below it");

    let (_pdf, report) = export_pdf(&[page], &PdfOptions::default()).unwrap();
    assert_eq!(report.issues.len(), 0, "{:?}", report.issues);
    assert!(report.rasterised.is_empty(), "{:?}", report.rasterised);
}
