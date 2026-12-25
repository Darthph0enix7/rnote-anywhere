//! PNG and JPEG output with tiny-skia.
//!
//! A page is drawn by replaying its commands onto a tiny-skia pixmap. Bitmaps
//! are drawn premultiplied as they come in, SVG images are rendered with
//! resvg. Clips are implemented with a mask that is intersected with each clip
//! path; a `Save` and `Restore` push and pop the mask, so a clip never leaks
//! past its scope.

use ink_compose::scene::DrawCmd;
use kurbo::{Affine, BezPath, PathEl};
use piet::{LineCap, LineJoin, StrokeStyle};
use tiny_skia::{FillRule, Mask, Paint, Pixmap, PixmapPaint, Transform};

use crate::export::{self as shared, ItemOutcome};
use crate::{Area, Error, ExportReport, Item, JpegOptions, Page, PngOptions, RasterOutput, Result};

/// Rounds a length in document units up to a pixel count, checked.
fn checked_ceil(v: f64, dim: &str, what: &str) -> Result<u32> {
    if !v.is_finite() || v < 0.0 {
        return Err(Error::TooLarge(format!(
            "{what} {dim} {v} cannot be converted to pixels"
        )));
    }
    let rounded = (v - 1e-6).ceil().max(1.0);
    if rounded > u32::MAX as f64 {
        return Err(Error::TooLarge(format!(
            "{what} {dim} {rounded} is too large"
        )));
    }
    Ok(rounded as u32)
}

/// The pixel size for an area at a scale, checked before allocating.
fn pixel_size(area: &Area, scale: f64, what: &str) -> Result<(u32, u32)> {
    if !scale.is_finite() || scale <= 0.0 {
        return Err(Error::InvalidOption(format!(
            "{what} scale {scale} is not positive"
        )));
    }
    let w = checked_ceil(area.width * scale, "width", what)?;
    let h = checked_ceil(area.height * scale, "height", what)?;
    checked_pixels(w, h)
}

/// Rejects pixel sizes that cannot reasonably be allocated.
fn checked_pixels(w: u32, h: u32) -> Result<(u32, u32)> {
    const MAX_PIXELS: u64 = 1u64 << 30; // 2^30 pixels, 4 GiB of RGBA
    let pixels = w as u64 * h as u64;
    if pixels > MAX_PIXELS {
        return Err(Error::TooLarge(format!(
            "{w}x{h} pixels is larger than {MAX_PIXELS} pixels"
        )));
    }
    Ok((w, h))
}

/// Draws the page into a premultiplied RGBA8 bitmap of `width`×`height`
/// pixels, starting at the top left of `area` (document units).
///
/// The scale is used exactly. Stretching the area to whole pixels instead would move content by up
/// to half a pixel towards the bottom right.
pub(crate) fn render(
    page: &Page,
    area: Option<Area>,
    width: u32,
    height: u32,
    scale: f64,
    fonts: &crate::Fonts,
) -> Result<(Vec<u8>, ExportReport)> {
    shared::check_page(page)?;
    let area = match area {
        Some(area) => match area.clip_to(page)? {
            Some(a) => a,
            None => {
                return Err(Error::InvalidOption(
                    "export area does not overlap the page".to_string(),
                ));
            }
        },
        None => Area::of_page(page),
    };
    if width == 0 || height == 0 {
        return Err(Error::TooLarge(format!(
            "raster size {width}x{height} is empty"
        )));
    }
    let (width, height) = checked_pixels(width, height)?;
    let mut pixmap = Pixmap::new(width, height)
        .ok_or_else(|| Error::TooLarge(format!("cannot allocate {width}x{height} pixels")))?;
    let mut report = ExportReport {
        pages: 1,
        ..Default::default()
    };
    let (items, issues) = page.checked_items();
    report.issues.extend(issues);

    let base = Affine::translate((-area.x, -area.y)).then_scale(scale);

    if let Some(bg) = page.background {
        pixmap.fill(straight_color(bg));
    }

    let mut bitmap_seen: std::collections::HashSet<(u32, u32, u64)> =
        std::collections::HashSet::new();
    for (index, item) in items {
        let outcome = match item {
            Item::Commands(cmds) => match draw_commands(&mut pixmap, cmds, base) {
                Ok(()) => ItemOutcome::Drawn,
                Err(reason) => ItemOutcome::Skipped(reason),
            },
            Item::Bitmap(bitmap) => match draw_bitmap(&mut pixmap, bitmap, base) {
                Ok(()) => {
                    if bitmap_seen.insert(shared::bitmap_key(bitmap)) {
                        report.bitmaps_embedded += 1;
                    }
                    ItemOutcome::Drawn
                }
                Err(reason) => ItemOutcome::Skipped(reason),
            },
            Item::Svg(svg) => {
                let outcome = draw_svg(&mut pixmap, svg, base, fonts);
                if matches!(outcome, ItemOutcome::Drawn | ItemOutcome::Partial(_)) {
                    report.svg_groups += 1;
                }
                outcome
            }
        };
        shared::apply_outcome(&mut report, index, outcome);
    }
    shared::sort_issues(&mut report.issues);
    Ok((pixmap.data().to_vec(), report))
}

/// Renders one SVG image with resvg onto the page. The source's own
/// rectangle `(0,0)..(size)` is mapped onto the placed rectangle and through
/// the item's affine, then through the area's base transform. The tree is
/// rendered into a layer the size of the output and composited, so it is
/// sampled at output resolution.
fn draw_svg(
    pixmap: &mut Pixmap,
    svg: &crate::SvgImage,
    base: Affine,
    fonts: &crate::Fonts,
) -> ItemOutcome {
    let prepared = match crate::svgembed::prepare(svg, fonts) {
        Ok(p) => p,
        Err(reason) => return ItemOutcome::Skipped(reason),
    };
    let size = prepared.tree.size();
    let place = base * svg.placement([size.width() as f64, size.height() as f64]);
    let Some(mut layer) = Pixmap::new(pixmap.width(), pixmap.height()) else {
        return ItemOutcome::Skipped("SVG layer could not be allocated".to_string());
    };
    resvg::render(&prepared.tree, to_ts(place), &mut layer.as_mut());
    pixmap.draw_pixmap(
        0,
        0,
        layer.as_ref(),
        &PixmapPaint::default(),
        Transform::identity(),
        None,
    );
    match prepared.text_issue() {
        Some(reason) => ItemOutcome::Partial(reason),
        None => ItemOutcome::Drawn,
    }
}

fn straight_color(rgba: u32) -> tiny_skia::Color {
    let r = ((rgba >> 24) & 0xff) as f32 / 255.0;
    let g = ((rgba >> 16) & 0xff) as f32 / 255.0;
    let b = ((rgba >> 8) & 0xff) as f32 / 255.0;
    let a = (rgba & 0xff) as f32 / 255.0;
    tiny_skia::Color::from_rgba(r, g, b, a).unwrap_or(tiny_skia::Color::TRANSPARENT)
}

fn to_ts(a: Affine) -> Transform {
    let [a0, a1, a2, a3, a4, a5] = a.as_coeffs();
    Transform::from_row(
        a0 as f32, a1 as f32, a2 as f32, a3 as f32, a4 as f32, a5 as f32,
    )
}

fn to_path(path: &BezPath) -> Option<tiny_skia::Path> {
    let mut pb = tiny_skia::PathBuilder::new();
    let mut last = kurbo::Point::ZERO;
    for el in path.elements() {
        match *el {
            PathEl::MoveTo(p) => pb.move_to(p.x as f32, p.y as f32),
            PathEl::LineTo(p) => pb.line_to(p.x as f32, p.y as f32),
            PathEl::QuadTo(a, b) => match turning_points(last, &[a, b]) {
                Some(points) => line_through(&mut pb, &points, b),
                None => pb.quad_to(a.x as f32, a.y as f32, b.x as f32, b.y as f32),
            },
            PathEl::CurveTo(a, b, c) => match turning_points(last, &[a, b, c]) {
                Some(points) => line_through(&mut pb, &points, c),
                None => pb.cubic_to(
                    a.x as f32, a.y as f32, b.x as f32, b.y as f32, c.x as f32, c.y as f32,
                ),
            },
            PathEl::ClosePath => pb.close(),
        }
        if let Some(end) = el.end_point() {
            last = end;
        }
    }
    pb.finish()
}

/// Where a curve turns back, if all of its points lie on one line. None for real curves.
///
/// The rasteriser loses the part of such a curve that runs past its end, so it is drawn as lines.
fn turning_points(start: kurbo::Point, rest: &[kurbo::Point]) -> Option<Vec<kurbo::Point>> {
    use kurbo::{CubicBez, ParamCurve, ParamCurveExtrema, QuadBez};
    const TOLERANCE: f64 = 1e-6;
    let farthest =
        (rest.iter().copied()).max_by(|a, b| start.distance(*a).total_cmp(&start.distance(*b)))?;
    let direction = farthest - start;
    let length = direction.hypot();
    let is_straight = length > 0.0
        && (rest.iter()).all(|p| (direction.cross(*p - start) / length).abs() < TOLERANCE);
    if !is_straight {
        return None;
    }
    // Both axes turn at the same place on a line. Rounding can report it twice, which is harmless.
    Some(match *rest {
        [a, b] => {
            let curve = QuadBez::new(start, a, b);
            curve.extrema().iter().map(|&t| curve.eval(t)).collect()
        }
        [a, b, c] => {
            let curve = CubicBez::new(start, a, b, c);
            curve.extrema().iter().map(|&t| curve.eval(t)).collect()
        }
        _ => return None,
    })
}

fn line_through(pb: &mut tiny_skia::PathBuilder, points: &[kurbo::Point], end: kurbo::Point) {
    for p in points.iter().chain([&end]) {
        pb.line_to(p.x as f32, p.y as f32);
    }
}

fn stroke_of(width: f64, style: &StrokeStyle) -> tiny_skia::Stroke {
    let mut stroke = tiny_skia::Stroke {
        width: width as f32,
        miter_limit: match style.line_join {
            LineJoin::Miter { limit } => limit as f32,
            _ => 4.0,
        },
        line_cap: match style.line_cap {
            LineCap::Butt => tiny_skia::LineCap::Butt,
            LineCap::Round => tiny_skia::LineCap::Round,
            LineCap::Square => tiny_skia::LineCap::Square,
        },
        line_join: match style.line_join {
            LineJoin::Miter { .. } => tiny_skia::LineJoin::Miter,
            LineJoin::Round => tiny_skia::LineJoin::Round,
            LineJoin::Bevel => tiny_skia::LineJoin::Bevel,
        },
        dash: None,
    };
    if !style.dash_pattern.is_empty() {
        let list: Vec<f32> = style.dash_pattern.iter().map(|v| *v as f32).collect();
        stroke.dash = tiny_skia::StrokeDash::new(list, style.dash_offset as f32);
    }
    stroke
}

/// A clip mask for the bitmap. The page rectangle is the starting clip, so a
/// mask always starts fully opaque and is intersected with each clip path.
fn new_mask(pixmap: &Pixmap) -> Option<Mask> {
    let mut mask = Mask::new(pixmap.width(), pixmap.height())?;
    mask.data_mut().fill(0xff);
    Some(mask)
}

/// Intersects a mask with a clip path. A path that is empty or cannot be
/// converted hides everything: the mask is cleared.
fn intersect(mask: &mut Mask, path: &BezPath, transform: Transform, even_odd: bool) {
    let Some(ts_path) = to_path(path) else {
        mask.clear();
        return;
    };
    if path.is_empty() {
        mask.clear();
        return;
    }
    let rule = if even_odd {
        FillRule::EvenOdd
    } else {
        FillRule::Winding
    };
    mask.intersect_path(&ts_path, rule, true, transform);
}

struct Frame {
    transform: Affine,
    clip: Option<Mask>,
}

fn draw_commands(
    pixmap: &mut Pixmap,
    cmds: &[DrawCmd],
    base: Affine,
) -> std::result::Result<(), String> {
    let mut frames: Vec<Frame> = vec![Frame {
        transform: Affine::IDENTITY,
        clip: None,
    }];

    for cmd in cmds {
        let Some(top) = frames.last() else {
            return Err("frame stack is empty".to_string());
        };
        match cmd {
            DrawCmd::Save => {
                frames.push(Frame {
                    transform: top.transform,
                    clip: top.clip.clone(),
                });
            }
            DrawCmd::Restore => {
                if frames.len() == 1 {
                    return Err("restore without save".to_string());
                }
                frames.pop();
            }
            DrawCmd::Transform(a) => {
                if let Some(top) = frames.last_mut() {
                    top.transform *= *a;
                }
            }
            DrawCmd::Clip(path) => {
                let Some(top) = frames.last_mut() else {
                    return Err("frame stack is empty".to_string());
                };
                let total = base * top.transform;
                if top.clip.is_none() {
                    let Some(mask) = new_mask(pixmap) else {
                        return Err("clip mask could not be allocated".to_string());
                    };
                    top.clip = Some(mask);
                }
                if let Some(mask) = top.clip.as_mut() {
                    // An empty clip path hides everything that follows.
                    intersect(mask, path, to_ts(total), false);
                }
            }
            DrawCmd::Fill {
                path,
                rgba,
                even_odd,
            } => {
                if rgba & 0xff == 0 || path.is_empty() {
                    continue;
                }
                let Some(top) = frames.last() else {
                    return Err("frame stack is empty".to_string());
                };
                let total = base * top.transform;
                let Some(ts_path) = to_path(path) else {
                    continue;
                };
                let mut paint = solid_paint(*rgba);
                paint.anti_alias = true;
                let rule = if *even_odd {
                    FillRule::EvenOdd
                } else {
                    FillRule::Winding
                };
                pixmap.fill_path(&ts_path, &paint, rule, to_ts(total), top.clip.as_ref());
            }
            DrawCmd::Stroke {
                path,
                rgba,
                width,
                style,
            } => {
                if rgba & 0xff == 0 || path.is_empty() || *width <= 0.0 {
                    continue;
                }
                let Some(top) = frames.last() else {
                    return Err("frame stack is empty".to_string());
                };
                let total = base * top.transform;
                let Some(ts_path) = to_path(path) else {
                    continue;
                };
                let mut paint = solid_paint(*rgba);
                paint.anti_alias = true;
                let stroke = stroke_of(*width, style);
                pixmap.stroke_path(&ts_path, &paint, &stroke, to_ts(total), top.clip.as_ref());
            }
        }
    }
    while frames.len() > 1 {
        frames.pop();
    }
    Ok(())
}

/// A solid paint for a colour.
fn solid_paint(rgba: u32) -> Paint<'static> {
    let mut paint = Paint::default();
    paint.set_color(
        tiny_skia::Color::from_rgba(
            ((rgba >> 24) & 0xff) as f32 / 255.0,
            ((rgba >> 16) & 0xff) as f32 / 255.0,
            ((rgba >> 8) & 0xff) as f32 / 255.0,
            (rgba & 0xff) as f32 / 255.0,
        )
        .unwrap_or(tiny_skia::Color::TRANSPARENT),
    );
    paint
}

fn draw_bitmap(
    pixmap: &mut Pixmap,
    bitmap: &crate::Bitmap,
    base: Affine,
) -> std::result::Result<(), String> {
    bitmap.check()?;
    let Some(src) = Pixmap::from_vec(
        bitmap.pixels.clone(),
        tiny_skia::IntSize::from_wh(bitmap.width, bitmap.height)
            .ok_or_else(|| "bitmap size is invalid".to_string())?,
    ) else {
        return Err("bitmap pixel data is not premultiplied RGBA".to_string());
    };
    // The pixel rectangle is mapped onto the page.
    let transform = to_ts(base * bitmap.placement());
    let paint = PixmapPaint {
        quality: tiny_skia::FilterQuality::Bilinear,
        ..Default::default()
    };
    pixmap.draw_pixmap(0, 0, src.as_ref(), &paint, transform, None);
    Ok(())
}

/// Encodes a premultiplied RGBA8 bitmap as PNG, straight alpha.
fn encode_png(data: &[u8], width: u32, height: u32) -> Result<Vec<u8>> {
    let straight = crate::premul_to_straight(data);
    let mut out = Vec::new();
    {
        let mut encoder = png::Encoder::new(&mut out, width, height);
        encoder.set_color(png::ColorType::Rgba);
        encoder.set_depth(png::BitDepth::Eight);
        let mut writer = encoder
            .write_header()
            .map_err(|e| Error::InvalidBitmap(e.to_string()))?;
        writer
            .write_image_data(&straight)
            .map_err(|e| Error::InvalidBitmap(e.to_string()))?;
        writer
            .finish()
            .map_err(|e| Error::InvalidBitmap(e.to_string()))?;
    }
    Ok(out)
}

/// Draws premultiplied RGBA onto an opaque white background, returning RGB.
fn composite_on_white(data: &[u8]) -> Vec<u8> {
    let mut rgb = Vec::with_capacity(data.len() / 4 * 3);
    for px in data.chunks_exact(4) {
        let inv = 255 - px[3] as u32;
        rgb.push((px[0] as u32 + inv).min(255) as u8);
        rgb.push((px[1] as u32 + inv).min(255) as u8);
        rgb.push((px[2] as u32 + inv).min(255) as u8);
    }
    rgb
}

fn resolve_area(page: &Page, area: Option<Area>) -> Result<Area> {
    match area {
        Some(area) => area.clip_to(page)?.ok_or_else(|| {
            Error::InvalidOption("export area does not overlap the page".to_string())
        }),
        None => Ok(Area::of_page(page)),
    }
}

/// Exports one page as PNG.
pub(crate) fn export_png(page: &Page, options: &PngOptions) -> Result<RasterOutput> {
    shared::check_page(page)?;
    let area = resolve_area(page, options.area)?;
    let (w, h) = pixel_size(&area, options.scale, "PNG")?;
    let (data, report) = render(page, Some(area), w, h, options.scale, &options.fonts)?;
    let bytes = encode_png(&data, w, h)?;
    Ok(RasterOutput {
        bytes,
        width: w,
        height: h,
        report,
    })
}

/// Exports one page as JPEG. Transparent pixels are drawn on white.
pub(crate) fn export_jpeg(page: &Page, options: &JpegOptions) -> Result<RasterOutput> {
    shared::check_page(page)?;
    if options.quality == 0 || options.quality > 100 {
        return Err(Error::InvalidOption(format!(
            "JPEG quality {} is not between 1 and 100",
            options.quality
        )));
    }
    let area = resolve_area(page, options.area)?;
    let (w, h) = pixel_size(&area, options.scale, "JPEG")?;
    let (data, report) = render(page, Some(area), w, h, options.scale, &options.fonts)?;
    if w > u16::MAX as u32 || h > u16::MAX as u32 {
        return Err(Error::TooLarge(format!(
            "{w}x{h} is larger than the JPEG limit of 65535 pixels per side"
        )));
    }
    let rgb = composite_on_white(&data);
    let mut out = Vec::new();
    let encoder = jpeg_encoder::Encoder::new(&mut out, options.quality);
    encoder
        .encode(&rgb, w as u16, h as u16, jpeg_encoder::ColorType::Rgb)
        .map_err(|e| Error::InvalidBitmap(format!("JPEG encode failed: {e:?}")))?;
    Ok(RasterOutput {
        bytes: out,
        width: w,
        height: h,
        report,
    })
}
