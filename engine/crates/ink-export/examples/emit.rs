//! Writes one test page per feature as PNG, SVG and PDF, for comparing the
//! exports against independent renderers (poppler for the PDF, a browser for
//! the SVG).
//!
//! Usage: emit <out_dir> [font_dir]
//!
//! The fonts of `font_dir` (the web package's bundled fonts) are passed to
//! every export when the directory exists, so SVG text is drawn.

use ink_compose::scene::DrawCmd;
use ink_export::*;
use kurbo::{Affine, BezPath, Shape};
use piet::{LineCap, LineJoin, StrokeStyle};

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

fn svg_png(uri: &str) -> String {
    format!(
        r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <g transform="translate(10 10)"><image x="5" y="5" width="20" height="20" href="{uri}"/></g>
</svg>"##
    )
}

fn svg_item(source: String, half: [f64; 2], at: (f64, f64)) -> SvgImage {
    SvgImage {
        intrinsic_size: [2.0 * half[0], 2.0 * half[1]],
        source,
        half_extents: half,
        affine: Affine::translate(at),
    }
}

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

fn jpeg_color(w: u16, h: u16, rgb: [u8; 3]) -> Vec<u8> {
    let mut px = Vec::new();
    for _ in 0..(w as usize * h as usize) {
        px.extend_from_slice(&rgb);
    }
    let mut out = Vec::new();
    jpeg_encoder::Encoder::new(&mut out, 95)
        .encode(&px, w, h, jpeg_encoder::ColorType::Rgb)
        .unwrap();
    out
}

fn checker_bitmap() -> Bitmap {
    let mut px = vec![0u8; 8 * 4 * 4];
    for y in 0..4u32 {
        for x in 0..8u32 {
            let i = ((y * 8 + x) * 4) as usize;
            if x < 4 {
                px[i..i + 4].copy_from_slice(&[255, 0, 0, 255]);
            } else {
                px[i..i + 4].copy_from_slice(&[0, 0, 127, 127]);
            }
        }
    }
    Bitmap {
        width: 8,
        height: 4,
        pixels: px,
        half_extents: [24.0, 12.0],
        affine: Affine::translate((50.0, 50.0)),
    }
}

fn page(items: Vec<Item>) -> Page {
    let mut p = Page::new(100.0, 100.0).with_background(0xffffffff);
    p.items = items;
    p
}

fn pages() -> Vec<(&'static str, Page)> {
    let mut out: Vec<(&'static str, Page)> = Vec::new();

    // A plain command page with fills, strokes, clips, transforms, dashes.
    {
        let mut cmds = vec![fill(rect(10.0, 10.0, 40.0, 40.0), 0xff0000ff)];
        let mut style = StrokeStyle::new();
        style.line_cap = LineCap::Round;
        style.line_join = LineJoin::Round;
        style.set_dash_pattern(vec![8.0, 4.0]);
        let mut line = BezPath::new();
        line.move_to((10.0, 70.0));
        line.line_to((40.0, 90.0));
        line.line_to((80.0, 60.0));
        cmds.push(DrawCmd::Stroke {
            path: line,
            rgba: 0x0000ffff,
            width: 4.0,
            style,
        });
        cmds.push(DrawCmd::Save);
        cmds.push(DrawCmd::Transform(
            Affine::translate((60.0, 20.0)) * Affine::rotate(0.4),
        ));
        cmds.push(DrawCmd::Clip(rect(0.0, 0.0, 25.0, 25.0)));
        cmds.push(fill(rect(0.0, 0.0, 40.0, 40.0), 0x00cc0080));
        cmds.push(DrawCmd::Restore);
        cmds.push(fill(rect(70.0, 70.0, 90.0, 90.0), 0x00000080));
        out.push(("commands", page(vec![Item::Commands(cmds)])));
    }

    // A broken item followed by good items: the bad item's transform and
    // clip must not leak.
    {
        let bad = vec![
            DrawCmd::Save,
            DrawCmd::Transform(Affine::translate((40.0, 40.0))),
            DrawCmd::Clip(rect(0.0, 0.0, 10.0, 10.0)),
            DrawCmd::Restore,
            DrawCmd::Restore,
        ];
        out.push((
            "broken_then_good",
            page(vec![
                Item::Commands(bad),
                Item::Commands(vec![fill(rect(10.0, 10.0, 30.0, 30.0), 0xff000080)]),
                Item::Bitmap(checker_bitmap()),
                Item::Svg(svg_item(
                    r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#ff8000"/><stop offset="1" stop-color="#8000ff"/></linearGradient></defs>
  <rect x="4" y="4" width="32" height="32" fill="url(#g)"/>
</svg>"##
                        .to_string(),
                    [18.0, 18.0],
                    (75.0, 80.0),
                )),
                Item::Commands(vec![fill(rect(45.0, 45.0, 55.0, 55.0), 0x008000ff)]),
            ]),
        ));
    }

    // An SVG image with a group transform, an embedded PNG and a different
    // view box origin and size.
    {
        let uri = data_uri("image/png", &one_px_png([255, 0, 0, 255]));
        out.push((
            "svg_image_transform",
            page(vec![Item::Svg(svg_item(
                svg_png(&uri),
                [20.0, 20.0],
                (50.0, 50.0),
            ))]),
        ));
        // A nested SVG image (data URL) with its own viewBox offset and a
        // non-square size, inside a translated group.
        let inner = r##"<svg xmlns="http://www.w3.org/2000/svg" width="20" height="10" viewBox="10 5 20 10"><rect x="10" y="5" width="10" height="10" fill="#ff0000"/><rect x="20" y="5" width="10" height="10" fill="#0000ff"/></svg>"##;
        let src = format!(
            r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <g transform="translate(10 10)"><image x="5" y="5" width="20" height="10" href="{}"/></g>
</svg>"##,
            data_uri("image/svg+xml", inner.as_bytes())
        );
        out.push((
            "svg_nested_svg_image",
            page(vec![Item::Svg(svg_item(src, [20.0, 20.0], (50.0, 50.0)))]),
        ));
        // View box 10..50 (does not start at 0) with a non-square size.
        let src = format!(
            r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="20" viewBox="10 10 40 20">
  <rect x="10" y="10" width="20" height="20" fill="#ff0000"/>
  <rect x="30" y="10" width="20" height="20" fill="#0000ff"/>
  <image x="20" y="10" width="20" height="20" href="{uri}"/>
</svg>"##
        );
        out.push((
            "svg_viewbox_offset_nonsquare",
            page(vec![Item::Svg(svg_item(src, [30.0, 15.0], (50.0, 50.0)))]),
        ));
    }

    // Embedded JPEG and GIF (GIF 1x1 is generated by hand).
    {
        let jpeg = jpeg_color(16, 16, [0, 160, 0]);
        let src = format!(
            r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <image x="5" y="5" width="30" height="30" href="{}"/>
</svg>"##,
            data_uri("image/jpeg", &jpeg)
        );
        out.push((
            "svg_embedded_jpeg",
            page(vec![Item::Svg(svg_item(src, [20.0, 20.0], (50.0, 50.0)))]),
        ));
        // A 2x2 GIF: a 2-entry global palette (red, blue), index 0 for the
        // first two pixels and 1 for the last two rows.
        let gif = gif_2x2();
        let src = format!(
            r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <image x="5" y="5" width="30" height="30" href="{}"/>
</svg>"##,
            data_uri("image/gif", &gif)
        );
        out.push((
            "svg_embedded_gif",
            page(vec![Item::Svg(svg_item(src, [20.0, 20.0], (50.0, 50.0)))]),
        ));
    }

    // Text without fonts (reported) and with fonts (drawn).
    {
        let text_svg =
            r##"<svg xmlns="http://www.w3.org/2000/svg" width="80" height="40" viewBox="0 0 80 40">
  <text x="10" y="30" font-size="24" fill="#000000">Hi</text>
</svg>"##
                .to_string();
        out.push((
            "svg_text_no_fonts",
            page(vec![Item::Svg(svg_item(
                text_svg.clone(),
                [20.0, 20.0],
                (50.0, 50.0),
            ))]),
        ));
        out.push((
            "svg_text_fonts",
            page(vec![Item::Svg(svg_item(
                text_svg,
                [20.0, 20.0],
                (50.0, 50.0),
            ))]),
        ));
    }

    // Clip transforms, objectBoundingBox units, nested clip, empty draw clip.
    {
        let clip_svg = r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <defs>
    <clipPath id="c" transform="translate(10 10)"><rect x="0" y="0" width="20" height="20"/></clipPath>
    <clipPath id="o"><rect x="0" y="0" width="12" height="40"/></clipPath>
    <clipPath id="i" clip-path="url(#o)"><rect x="0" y="0" width="40" height="12"/></clipPath>
    <clipPath id="b" clipPathUnits="objectBoundingBox"><rect x="0" y="0" width="0.5" height="1"/></clipPath>
  </defs>
  <rect x="0" y="0" width="40" height="40" fill="#ff0000" clip-path="url(#c)"/>
  <rect x="20" y="20" width="20" height="20" fill="#00a000ff" clip-path="url(#i)"/>
  <rect x="26" y="2" width="12" height="16" fill="#0000ff" clip-path="url(#b)"/>
</svg>"##
            .to_string();
        out.push((
            "svg_clips",
            page(vec![Item::Svg(svg_item(
                clip_svg,
                [20.0, 20.0],
                (50.0, 50.0),
            ))]),
        ));
        out.push((
            "draw_empty_clip",
            page(vec![Item::Commands(vec![
                DrawCmd::Clip(BezPath::new()),
                fill(rect(0.0, 0.0, 100.0, 100.0), 0xff0000ff),
            ])]),
        ));
    }

    // Blend mode, isolation and group opacity.
    {
        let blend =
            r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <rect x="0" y="0" width="40" height="40" fill="#ff0000"/>
  <g style="mix-blend-mode:multiply"><rect x="0" y="0" width="40" height="40" fill="#808080"/></g>
  <g style="mix-blend-mode:screen"><rect x="0" y="0" width="40" height="20" fill="#0000ff"/></g>
</svg>"##
                .to_string();
        out.push((
            "svg_blend",
            page(vec![Item::Svg(svg_item(blend, [20.0, 20.0], (50.0, 50.0)))]),
        ));
        let opacity = r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <g opacity="0.5"><rect x="0" y="0" width="30" height="40" fill="#ff0000"/><rect x="10" y="0" width="30" height="40" fill="#0000ff"/></g>
  <g style="isolation:isolate" opacity="0.5"><rect x="15" y="15" width="10" height="10" fill="#00ff00"/></g>
</svg>"##
            .to_string();
        out.push((
            "svg_group_opacity",
            page(vec![Item::Svg(svg_item(
                opacity,
                [20.0, 20.0],
                (50.0, 50.0),
            ))]),
        ));
    }

    // Two SVG images with the same ids on one page, and non-square images.
    {
        let mk = |at: (f64, f64)| {
            Item::Svg(svg_item(
                r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="30" viewBox="0 0 40 30">
  <defs>
    <linearGradient id="g" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#ff0000"/><stop offset="1" stop-color="#00ff00"/></linearGradient>
    <clipPath id="c"><rect x="2" y="2" width="36" height="26"/></clipPath>
  </defs>
  <g clip-path="url(#c)"><rect x="0" y="0" width="40" height="30" fill="url(#g)"/></g>
</svg>"##
                    .to_string(),
                [16.0, 12.0],
                at,
            ))
        };
        out.push((
            "svg_two_same_ids",
            page(vec![mk((30.0, 30.0)), mk((70.0, 70.0))]),
        ));
    }

    // Scale factors other than 1: a page exported at 2x in the script, plus
    // an SVG image scaled up by its half extents.
    {
        let uri = data_uri("image/png", &one_px_png([0, 0, 255, 255]));
        out.push((
            "svg_scaled_up",
            page(vec![Item::Svg(svg_item(
                svg_png(&uri),
                [40.0, 40.0],
                (50.0, 50.0),
            ))]),
        ));
        out.push((
            "bitmap_nonsquare_rotated",
            page(vec![Item::Bitmap(Bitmap {
                affine: Affine::translate((50.0, 50.0)) * Affine::rotate(0.35),
                ..checker_bitmap()
            })]),
        ));
    }

    // Filter -> rasterised in the PDF and counted.
    {
        let filter =
            r##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40" viewBox="0 0 40 40">
  <defs><filter id="f"><feGaussianBlur stdDeviation="2"/></filter></defs>
  <rect x="8" y="8" width="24" height="24" fill="#00ff00" filter="url(#f)"/>
</svg>"##
                .to_string();
        out.push((
            "svg_filter_rasterised",
            page(vec![Item::Svg(svg_item(
                filter,
                [20.0, 20.0],
                (50.0, 50.0),
            ))]),
        ));
    }

    out
}

/// A 2x2 GIF: top row red, bottom row blue. Each pixel is its own LZW clear
/// run, which keeps the encoder trivial and the file valid.
fn gif_2x2() -> Vec<u8> {
    fn pack(codes: &[(u32, u32)]) -> Vec<u8> {
        let mut bytes = Vec::new();
        let mut acc: u32 = 0;
        let mut bits: u32 = 0;
        for (code, size) in codes {
            acc |= code << bits;
            bits += size;
            while bits >= 8 {
                bytes.push((acc & 0xff) as u8);
                acc >>= 8;
                bits -= 8;
            }
        }
        if bits > 0 {
            bytes.push((acc & 0xff) as u8);
        }
        bytes
    }
    // clear(4), 0, clear, 0, clear, 1, clear, 1, end(5), all 3-bit codes.
    let data = pack(&[
        (4, 3),
        (0, 3),
        (4, 3),
        (0, 3),
        (4, 3),
        (1, 3),
        (4, 3),
        (1, 3),
        (5, 3),
    ]);
    let mut g = Vec::new();
    g.extend_from_slice(b"GIF89a");
    g.extend_from_slice(&[2, 0, 2, 0]); // 2x2
    g.push(0x80 | 0x01); // global palette, 4 entries
    g.push(0); // background
    g.push(0); // aspect
    for c in [[255u8, 0, 0], [0, 0, 255], [0, 0, 0], [255, 255, 255]] {
        g.extend_from_slice(&c);
    }
    g.push(0x2c); // image descriptor
    g.extend_from_slice(&[0, 0, 0, 0, 2, 0, 2, 0, 0]); // at 0,0, 2x2, no local palette
    g.push(2); // LZW minimum code size
    g.push(data.len() as u8);
    g.extend_from_slice(&data);
    g.push(0);
    g.push(0x3b); // trailer
    g
}

fn main() {
    let mut args = std::env::args().skip(1);
    let dir = args.next().unwrap_or_else(|| "out".to_string());
    let font_dir = args.next().unwrap_or_default();
    std::fs::create_dir_all(&dir).unwrap();

    // Fonts: the given directory, or the web package's bundled fonts. The
    // example runs with the engine directory as its working directory.
    let dirs: Vec<String> = if font_dir.is_empty() {
        vec![
            "../web/src/engine-pkg/fonts".to_string(),
            "../../web/src/engine-pkg/fonts".to_string(),
            "/usr/share/fonts/truetype/dejavu".to_string(),
        ]
    } else {
        vec![font_dir.clone()]
    };
    let mut font_files: Vec<Vec<u8>> = Vec::new();
    let mut used_dir = String::new();
    for d in &dirs {
        let Ok(entries) = std::fs::read_dir(d) else {
            continue;
        };
        for e in entries.filter_map(|e| e.ok()) {
            let p = e.path();
            if p.extension().and_then(|e| e.to_str()) == Some("ttf") {
                if let Ok(bytes) = std::fs::read(&p) {
                    font_files.push(bytes);
                }
            }
        }
        if !font_files.is_empty() {
            used_dir = d.clone();
            break;
        }
    }
    font_files.sort();
    let fonts = Fonts::new(font_files);
    println!("fonts: {} faces from {used_dir}", fonts.face_count());

    let all = pages();
    // Text pages get the fonts; the no-fonts page gets none.
    let mut summary = Vec::new();
    for (name, p) in &all {
        let f = if *name == "svg_text_no_fonts" {
            Fonts::default()
        } else {
            fonts.clone()
        };
        let png = export_png(
            p,
            &PngOptions {
                scale: 1.0,
                area: None,
                fonts: f.clone(),
            },
        )
        .unwrap();
        std::fs::write(format!("{dir}/{name}.png"), &png.bytes).unwrap();
        let png2 = export_png(
            p,
            &PngOptions {
                scale: 2.0,
                area: None,
                fonts: f.clone(),
            },
        )
        .unwrap();
        std::fs::write(format!("{dir}/{name}@2x.png"), &png2.bytes).unwrap();
        let svg = export_svg(p, &SvgOptions { fonts: f.clone() }).unwrap();
        std::fs::write(format!("{dir}/{name}.svg"), &svg.svg).unwrap();
        let (pdf, report) = export_pdf(
            std::slice::from_ref(p),
            &PdfOptions {
                title: Some((*name).to_string()),
                raster_scale: None,
                fonts: f,
            },
        )
        .unwrap();
        std::fs::write(format!("{dir}/{name}.pdf"), &pdf).unwrap();
        let jpg = export_jpeg(
            p,
            &JpegOptions {
                quality: 92,
                ..Default::default()
            },
        )
        .unwrap();
        std::fs::write(format!("{dir}/{name}.jpg"), &jpg.bytes).unwrap();
        summary.push(format!(
            "{name}: svg issues={:?} rasterised={:?} | png issues={:?} | pdf issues={:?} rasterised={:?}",
            svg.report.issues, svg.report.rasterised, png.report.issues, report.issues, report.rasterised
        ));
    }

    // One page that combines many items after a deliberately broken SVG: a
    // commands item, a bitmap and every SVG source of the feature pages.
    let mut comb = Page::new(240.0, 200.0).with_background(0xffffffff);
    comb.push(Item::Svg(SvgImage {
        source: "<svg not closed".to_string(),
        intrinsic_size: [10.0, 10.0],
        half_extents: [5.0, 5.0],
        affine: Affine::IDENTITY,
    }));
    comb.push(Item::Commands(vec![
        DrawCmd::Save,
        DrawCmd::Transform(Affine::translate((120.0, 100.0)) * Affine::scale(0.5)),
        fill(rect(0.0, 0.0, 60.0, 60.0), 0xff0000ff),
        DrawCmd::Restore,
    ]));
    comb.push(Item::Bitmap(checker_bitmap()));
    let mut x = 10.0;
    for (_, p) in &all {
        for item in &p.items {
            if let Item::Svg(s) = item {
                let mut s2 = s.clone();
                s2.half_extents = [20.0, 16.0];
                s2.affine = Affine::translate((x, 30.0));
                comb.push(Item::Svg(s2));
                x += 40.0;
                if x > 220.0 {
                    x = 10.0;
                }
            }
        }
    }
    let png = export_png(
        &comb,
        &PngOptions {
            scale: 1.0,
            area: None,
            fonts: fonts.clone(),
        },
    )
    .unwrap();
    std::fs::write(format!("{dir}/combined.png"), &png.bytes).unwrap();
    let svg = export_svg(
        &comb,
        &SvgOptions {
            fonts: fonts.clone(),
        },
    )
    .unwrap();
    std::fs::write(format!("{dir}/combined.svg"), &svg.svg).unwrap();
    let (pdf, report) = export_pdf(
        std::slice::from_ref(&comb),
        &PdfOptions {
            title: Some("combined".to_string()),
            raster_scale: None,
            fonts: fonts.clone(),
        },
    )
    .unwrap();
    std::fs::write(format!("{dir}/combined.pdf"), &pdf).unwrap();
    summary.push(format!(
        "combined: png issues={:?} svg issues={:?} rasterised={:?} pdf issues={:?} rasterised={:?}",
        png.report.issues,
        svg.report.issues,
        svg.report.rasterised,
        report.issues,
        report.rasterised
    ));

    for line in &summary {
        println!("{line}");
    }
    println!("wrote {} pages to {dir}", all.len());
}
