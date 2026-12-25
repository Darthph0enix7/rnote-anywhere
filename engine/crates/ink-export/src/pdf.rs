//! PDF output with krilla.
//!
//! Pages are written in points (document units × 72 / 96). Recorded commands
//! stay vector paths. SVG images are converted with usvg: paths, gradients,
//! clips, blend groups and images are replayed as PDF content, and images that
//! use features krilla cannot express (filters, masks, patterns, GIF/WebP,
//! unsupported blend modes) are rasterised with resvg and counted in the
//! report.
//!
//! krilla's surface panics when pushes and pops do not balance, so every push
//! here goes through [`SurfaceExt`] which counts them, and every item cleans
//! up what it pushed before returning, error or not.
//!
//! Coordinates: a usvg group's `transform()` is relative to its parent, and
//! the reconcile walk applies every group's transform as it descends.
//! A usvg `Path` is in its parent's user space (no transform of its own); a
//! usvg `Image` node is wrapped by usvg in a group with the image's own
//! transform (view box placement), and the image's `bounding_box()` (the
//! image's own size, `(0,0)..(w,h)`) is what the image XObject covers in that
//! group's user space — `abs_bounding_box()` is in absolute canvas space and
//! must not be used.

use ink_compose::scene::DrawCmd;
use krilla::color::rgb;
use krilla::document::Document;
use krilla::geom::{Path, PathBuilder, Size, Transform};
use krilla::image::Image;
use krilla::metadata::Metadata;
use krilla::num::NormalizedF32;
use krilla::page::PageSettings;
use krilla::paint::{
    Fill, FillRule, LineCap, LineJoin, LinearGradient, RadialGradient, SpreadMethod, Stop, Stroke,
    StrokeDash,
};
use krilla::surface::Surface;
use kurbo::{Affine, BezPath, PathEl};
use piet::{LineCap as PietCap, LineJoin as PietJoin, StrokeStyle};
use usvg::{Node, Paint as UsvgPaint};

use crate::export::{self as shared, POINTS_PER_UNIT};
use crate::{Error, ExportIssue, ExportReport, Item, Page, PdfOptions, Rasterised, Result};

/// Exports pages as one PDF document.
pub(crate) fn export_pdf(pages: &[Page], options: &PdfOptions) -> Result<(Vec<u8>, ExportReport)> {
    if pages.is_empty() {
        return Err(Error::NoPages);
    }
    for page in pages {
        shared::check_page(page)?;
    }

    let mut report = ExportReport {
        pages: pages.len(),
        ..Default::default()
    };
    let mut bitmaps: std::collections::HashSet<(u32, u32, u64)> = std::collections::HashSet::new();
    let mut doc = Document::new();
    if let Some(title) = options.title.as_deref().filter(|t| !t.is_empty()) {
        doc.set_metadata(Metadata::new().title(title.to_string()));
    }

    for (page_index, page) in pages.iter().enumerate() {
        let width = (page.width * POINTS_PER_UNIT) as f32;
        let height = (page.height * POINTS_PER_UNIT) as f32;
        let settings = PageSettings::from_wh(width, height).ok_or_else(|| {
            Error::InvalidPage(format!(
                "page {}x{} does not fit a PDF page",
                page.width, page.height
            ))
        })?;
        let mut page_handle = doc.start_page_with(settings);
        let mut raw = page_handle.surface();
        let mut surface = SurfaceExt::new(&mut raw);
        surface.push_transform(&Transform::from_scale(
            POINTS_PER_UNIT as f32,
            POINTS_PER_UNIT as f32,
        ));
        if let Some(clip) = rect_path(page.width, page.height) {
            surface.push_clip(&clip, FillRule::NonZero);
        }
        if let (Some(bg), Some(rect)) = (page.background, rect_path(page.width, page.height)) {
            surface.raw.set_fill(Some(fill_solid(bg)));
            surface.raw.set_stroke(None);
            surface.raw.draw_path(&rect);
        }

        let issues_start = report.issues.len();
        let (kept, issues) = page.checked_items();
        for issue in issues {
            report.issues.push(issue);
        }
        for (index, item) in kept {
            let outcome = match item {
                Item::Commands(cmds) => match draw_commands(&mut surface, cmds) {
                    Ok(()) => shared::ItemOutcome::Drawn,
                    Err(reason) => shared::ItemOutcome::Skipped(reason),
                },
                Item::Bitmap(bitmap) => match draw_bitmap(&mut surface, bitmap) {
                    Ok(()) => shared::ItemOutcome::Drawn,
                    Err(reason) => shared::ItemOutcome::Skipped(reason),
                },
                Item::Svg(svg) => match crate::svgembed::prepare(svg, &options.fonts) {
                    Ok(prepared) => {
                        let reason = crate::svgembed::unrepresentable(&prepared);
                        let drawn = match reason {
                            Some(why) => draw_svg_raster(
                                &mut surface,
                                &prepared,
                                svg,
                                options.raster_scale(),
                            )
                            .map(|()| shared::ItemOutcome::Rasterised(why)),
                            None => draw_svg_tree(&mut surface, &prepared.tree, svg)
                                .map(|()| shared::ItemOutcome::Drawn),
                        };
                        match drawn {
                            Ok(outcome) => match prepared.text_issue() {
                                Some(issue) => shared::ItemOutcome::Partial(issue),
                                None => outcome,
                            },
                            Err(e) => shared::ItemOutcome::Skipped(e),
                        }
                    }
                    Err(reason) => shared::ItemOutcome::Skipped(reason),
                },
            };
            match outcome {
                shared::ItemOutcome::Drawn => {
                    if let Item::Bitmap(b) = item {
                        if bitmaps.insert(shared::bitmap_key(b)) {
                            report.bitmaps_embedded += 1;
                        }
                    } else if matches!(item, Item::Svg(_)) {
                        report.svg_groups += 1;
                    }
                }
                shared::ItemOutcome::Rasterised(reason) => {
                    report.rasterised.push(Rasterised {
                        item: index,
                        page: page_index,
                        reason,
                    });
                }
                shared::ItemOutcome::Skipped(reason) | shared::ItemOutcome::Partial(reason) => {
                    report.issues.push(ExportIssue {
                        item: index,
                        reason,
                    });
                }
            }
        }
        shared::sort_issues(&mut report.issues[issues_start..]);
        surface.unwind();
        surface.finish();
        drop(raw);
        drop(page_handle);
    }

    let bytes = doc.finish().map_err(|e| Error::Pdf(format!("{e:?}")))?;
    Ok((bytes, report))
}

/// Wraps a krilla surface so pushes and pops can never get out of step: the
/// surface panics when the count of pushes and pops does not match.
struct SurfaceExt<'a, 'b> {
    raw: &'a mut Surface<'b>,
    depth: usize,
}

impl<'a, 'b> SurfaceExt<'a, 'b> {
    fn new(raw: &'a mut Surface<'b>) -> Self {
        Self { raw, depth: 0 }
    }
    fn push_transform(&mut self, t: &Transform) {
        self.raw.push_transform(t);
        self.depth += 1;
    }
    fn push_clip(&mut self, path: &Path, rule: FillRule) {
        self.raw.push_clip_path(path, &rule);
        self.depth += 1;
    }
    fn push_opacity(&mut self, o: NormalizedF32) {
        self.raw.push_opacity(o);
        self.depth += 1;
    }
    fn push_blend_mode(&mut self, mode: krilla::blend::BlendMode) {
        self.raw.push_blend_mode(mode);
        self.depth += 1;
    }
    fn push_isolated(&mut self) {
        self.raw.push_isolated();
        self.depth += 1;
    }
    /// Pops back to `mark`.
    fn pop_to(&mut self, mark: usize) {
        while self.depth > mark {
            self.raw.pop();
            self.depth -= 1;
        }
    }
    /// Pops everything still open.
    fn unwind(&mut self) {
        self.pop_to(0);
    }
    fn finish(self) {}
}

/// krilla draws an image into `(0, 0)..(w, h)` of the current user space.
fn image_size(w: u32, h: u32) -> std::result::Result<Size, String> {
    Size::from_wh(w as f32, h as f32).ok_or_else(|| "invalid image size".to_string())
}

fn rect_path(width: f64, height: f64) -> Option<Path> {
    let rect = krilla::geom::Rect::from_xywh(0.0, 0.0, width as f32, height as f32)?;
    let mut pb = PathBuilder::new();
    pb.push_rect(rect);
    pb.finish()
}

fn fill_solid(rgba: u32) -> Fill {
    Fill {
        paint: rgb::Color::new(
            ((rgba >> 24) & 0xff) as u8,
            ((rgba >> 16) & 0xff) as u8,
            ((rgba >> 8) & 0xff) as u8,
        )
        .into(),
        opacity: opacity(((rgba & 0xff) as f32) / 255.0),
        rule: FillRule::default(),
    }
}

fn opacity(v: f32) -> NormalizedF32 {
    NormalizedF32::new(v.clamp(0.0, 1.0)).unwrap_or(NormalizedF32::ONE)
}

fn to_krilla_path(path: &BezPath) -> Option<Path> {
    let mut pb = PathBuilder::new();
    for el in path.elements() {
        match el {
            PathEl::MoveTo(p) => pb.move_to(p.x as f32, p.y as f32),
            PathEl::LineTo(p) => pb.line_to(p.x as f32, p.y as f32),
            PathEl::QuadTo(a, b) => pb.quad_to(a.x as f32, a.y as f32, b.x as f32, b.y as f32),
            PathEl::CurveTo(a, b, c) => pb.cubic_to(
                a.x as f32, a.y as f32, b.x as f32, b.y as f32, c.x as f32, c.y as f32,
            ),
            PathEl::ClosePath => pb.close(),
        }
    }
    pb.finish()
}

fn to_krilla_transform(a: Affine) -> Transform {
    let [a0, a1, a2, a3, a4, a5] = a.as_coeffs();
    Transform::from_row(
        a0 as f32, a1 as f32, a2 as f32, a3 as f32, a4 as f32, a5 as f32,
    )
}

/// Converts a usvg/tiny-skia transform.
fn ts_to_krilla(t: usvg::Transform) -> Transform {
    Transform::from_row(t.sx, t.ky, t.kx, t.sy, t.tx, t.ty)
}

fn stroke_of(width: f64, style: &StrokeStyle) -> Stroke {
    let miter_limit = match style.line_join {
        PietJoin::Miter { limit } => limit as f32,
        _ => 4.0,
    };
    Stroke {
        paint: rgb::Color::new(0, 0, 0).into(),
        width: width as f32,
        miter_limit,
        line_cap: match style.line_cap {
            PietCap::Butt => LineCap::Butt,
            PietCap::Round => LineCap::Round,
            PietCap::Square => LineCap::Square,
        },
        line_join: match style.line_join {
            PietJoin::Miter { .. } => LineJoin::Miter,
            PietJoin::Round => LineJoin::Round,
            PietJoin::Bevel => LineJoin::Bevel,
        },
        opacity: NormalizedF32::ONE,
        dash: if style.dash_pattern.is_empty() {
            None
        } else {
            Some(StrokeDash {
                array: style.dash_pattern.iter().map(|v| *v as f32).collect(),
                offset: style.dash_offset as f32,
            })
        },
    }
}

/// Draws recorded commands. Pops what it pushed before returning, so a broken
/// command list cannot unbalance the surface.
fn draw_commands(surface: &mut SurfaceExt, cmds: &[DrawCmd]) -> std::result::Result<(), String> {
    let mark = surface.depth;
    let mut saves: Vec<usize> = Vec::new();
    let mut result = Ok(());
    for cmd in cmds {
        match cmd {
            DrawCmd::Save => {
                saves.push(surface.depth);
            }
            DrawCmd::Restore => {
                let Some(target) = saves.pop() else {
                    result = Err("restore without save".to_string());
                    break;
                };
                surface.pop_to(target);
            }
            DrawCmd::Transform(a) => {
                surface.push_transform(&to_krilla_transform(*a));
            }
            DrawCmd::Clip(path) => match clip_to_krilla(path) {
                Some(ts) => surface.push_clip(&ts, FillRule::NonZero),
                None => match empty_clip() {
                    Some(c) => surface.push_clip(&c, FillRule::NonZero),
                    None => return Err("clip path could not be built".to_string()),
                },
            },
            DrawCmd::Fill {
                path,
                rgba,
                even_odd,
            } => {
                if rgba & 0xff == 0 || path.is_empty() {
                    continue;
                }
                let Some(ts) = to_krilla_path(path) else {
                    continue;
                };
                let mut fill = fill_solid(*rgba);
                fill.rule = if *even_odd {
                    FillRule::EvenOdd
                } else {
                    FillRule::NonZero
                };
                surface.raw.set_fill(Some(fill));
                surface.raw.set_stroke(None);
                surface.raw.draw_path(&ts);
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
                let Some(ts) = to_krilla_path(path) else {
                    continue;
                };
                let mut s = stroke_of(*width, style);
                s.paint = rgb::Color::new(
                    ((rgba >> 24) & 0xff) as u8,
                    ((rgba >> 16) & 0xff) as u8,
                    ((rgba >> 8) & 0xff) as u8,
                )
                .into();
                s.opacity = opacity(((rgba & 0xff) as f32) / 255.0);
                surface.raw.set_fill(None);
                surface.raw.set_stroke(Some(s));
                surface.raw.draw_path(&ts);
            }
        }
    }
    surface.pop_to(mark);
    result
}

/// A path for a clip: `None` when the path has no drawable geometry or is
/// empty, which means the clip hides everything (krilla's `push_clip_path`
/// on an empty path is a no-op clip, i.e. it would show everything).
fn clip_to_krilla(path: &BezPath) -> Option<Path> {
    if path.is_empty() {
        return None;
    }
    to_krilla_path(path)
}

/// A clip that hides everything. krilla skips paths whose bounds have no
/// area, so a zero-size rectangle would not clip; a tiny sliver far outside
/// the page is used, which clips all content away.
fn empty_clip() -> Option<Path> {
    let rect = krilla::geom::Rect::from_xywh(-4.0, -4.0, 1e-3, 1e-3)
        .or_else(|| krilla::geom::Rect::from_xywh(0.0, 0.0, 1.0, 1.0))?;
    let mut pb = PathBuilder::new();
    pb.push_rect(rect);
    pb.finish()
}

fn draw_bitmap(
    surface: &mut SurfaceExt,
    bitmap: &crate::Bitmap,
) -> std::result::Result<(), String> {
    bitmap.check()?;
    let straight = crate::premul_to_straight(&bitmap.pixels);
    let image = Image::from_rgba8(straight, bitmap.width, bitmap.height);
    let mark = surface.depth;
    // krilla draws the image into `(0,0)..(w,h)` of the current user space,
    // and the placement maps that pixel rectangle onto the page.
    surface.push_transform(&to_krilla_transform(bitmap.placement()));
    surface
        .raw
        .draw_image(image, image_size(bitmap.width, bitmap.height)?);
    surface.pop_to(mark);
    Ok(())
}

/// Draws an SVG image as vector content by walking the usvg tree.
fn draw_svg_tree(
    surface: &mut SurfaceExt,
    tree: &usvg::Tree,
    svg: &crate::SvgImage,
) -> std::result::Result<(), String> {
    let mark = surface.depth;
    let size = tree.size();
    surface.push_transform(&to_krilla_transform(
        svg.placement([size.width() as f64, size.height() as f64]),
    ));
    let result = draw_group(surface, tree.root());
    surface.pop_to(mark);
    result
}

/// Push order for a group, outermost first:
///  * the group's transform;
///  * the clip (baked into one path in the group's user space, see
///    [`clip_path_to_krilla`], plus any clip on the clip path itself);
///  * a blend mode, and an isolated layer when the group blends or isolates,
///    so the group is painted as one transparency group as SVG requires;
///  * an opacity below 1, applied to the group's contents as one.
///
/// Every push made here is popped again before returning (also on error), so
/// a broken group cannot leave transforms or clips active for later items.
fn draw_group(surface: &mut SurfaceExt, group: &usvg::Group) -> std::result::Result<(), String> {
    let mark = surface.depth;
    let result = (|| -> std::result::Result<(), String> {
        let t = group.transform();
        if !t.is_identity() {
            surface.push_transform(&ts_to_krilla(t));
        }
        if let Some(clip) = group.clip_path() {
            push_clip_chain(surface, clip)?;
        }
        let op = group.opacity().get();
        if group.blend_mode() != usvg::BlendMode::Normal {
            // PDF blend modes apply when an object is painted; the group is
            // painted as one transparency group, so the blend mode sits on
            // that group.
            surface.push_blend_mode(usvg_blend_mode(group.blend_mode()));
            surface.push_isolated();
        } else if group.isolate() {
            surface.push_isolated();
        }
        if op < 1.0 {
            surface.push_opacity(NormalizedF32::new(op).unwrap_or(NormalizedF32::ONE));
        }
        for node in group.children() {
            let mark = surface.depth;
            let r = match node {
                Node::Group(g) => draw_group(surface, g),
                Node::Path(p) => draw_usvg_path(surface, p),
                Node::Image(img) => draw_usvg_image(surface, img),
                Node::Text(t) => draw_group(surface, t.flattened()),
            };
            surface.pop_to(mark);
            r?;
        }
        Ok(())
    })();
    surface.pop_to(mark);
    result
}

fn usvg_blend_mode(mode: usvg::BlendMode) -> krilla::blend::BlendMode {
    use krilla::blend::BlendMode as K;
    match mode {
        usvg::BlendMode::Normal => K::Normal,
        usvg::BlendMode::Multiply => K::Multiply,
        usvg::BlendMode::Screen => K::Screen,
        usvg::BlendMode::Overlay => K::Overlay,
        usvg::BlendMode::Darken => K::Darken,
        usvg::BlendMode::Lighten => K::Lighten,
        usvg::BlendMode::ColorDodge => K::ColorDodge,
        usvg::BlendMode::ColorBurn => K::ColorBurn,
        usvg::BlendMode::HardLight => K::HardLight,
        usvg::BlendMode::SoftLight => K::SoftLight,
        usvg::BlendMode::Difference => K::Difference,
        usvg::BlendMode::Exclusion => K::Exclusion,
        usvg::BlendMode::Hue => K::Hue,
        usvg::BlendMode::Saturation => K::Saturation,
        usvg::BlendMode::Color => K::Color,
        usvg::BlendMode::Luminosity => K::Luminosity,
    }
}

/// A clip path as one krilla path in the group's user space, with its clip
/// rule.
///
/// A usvg `ClipPath` holds its own `transform` (`clipPath` `transform=
/// "..."`; usvg folds `clipPathUnits="objectBoundingBox"` into it), children
/// in that coordinate system (shapes, or groups when a nested `clip-path`
/// brought them), and optionally another clip path that clips the clip path
/// itself. krilla's `push_clip_path` intersects a path in current user space
/// with the current clip, so the clip path's transform and every group's
/// transform inside it are baked into the path here instead of being pushed
/// as content transforms, and the rule is the fill rule of the clip shapes.
/// Returns `None` when the clip has no drawable shape, which hides
/// everything.
fn clip_path_to_krilla(clip: &usvg::ClipPath) -> Option<(PathBuilder, FillRule)> {
    let mut pb = PathBuilder::new();
    let mut rule = FillRule::NonZero;
    let mut any = false;
    collect_clip(&mut pb, clip.root(), &clip.transform(), &mut rule, &mut any);
    if !any {
        return None;
    }
    Some((pb, rule))
}

/// Pushes one clip path as a clip in the group's user space, then the clip
/// path that clips it (`clip-path` on the `clipPath` element) as another
/// intersection.
fn push_clip_chain(
    surface: &mut SurfaceExt,
    clip: &usvg::ClipPath,
) -> std::result::Result<(), String> {
    match clip_path_to_krilla(clip) {
        Some((pb, rule)) => match pb.finish() {
            Some(p) => surface.push_clip(&p, rule),
            None => match empty_clip() {
                Some(c) => surface.push_clip(&c, FillRule::NonZero),
                None => return Err("clip path could not be built".to_string()),
            },
        },
        None => match empty_clip() {
            Some(c) => surface.push_clip(&c, FillRule::NonZero),
            None => return Err("clip path could not be built".to_string()),
        },
    }
    if let Some(outer) = clip.clip_path() {
        push_clip_chain(surface, outer)?;
    }
    Ok(())
}

/// Collects the shapes of a clip group into `pb`, baking the transform chain
/// into the geometry.
fn collect_clip(
    pb: &mut PathBuilder,
    group: &usvg::Group,
    transform: &usvg::Transform,
    rule: &mut FillRule,
    any: &mut bool,
) {
    let t = transform.pre_concat(group.transform());
    for node in group.children() {
        match node {
            Node::Path(p) => {
                if !p.is_visible() {
                    continue;
                }
                if let Some(f) = p.fill() {
                    *rule = usvg_fill_rule(f.rule());
                }
                *any = true;
                append_transformed(pb, p.data(), &t);
            }
            Node::Group(g) => collect_clip(pb, g, &t, rule, any),
            Node::Text(tg) => collect_clip(pb, tg.flattened(), &t, rule, any),
            _ => {}
        }
    }
}

fn append_transformed(pb: &mut PathBuilder, path: &tiny_skia::Path, t: &usvg::Transform) {
    let Some(p) = path.clone().transform(*t) else {
        return;
    };
    append_tiny_skia_path(pb, &p);
}

fn append_tiny_skia_path(pb: &mut PathBuilder, path: &tiny_skia::Path) {
    use tiny_skia::PathSegment;
    for seg in path.segments() {
        match seg {
            PathSegment::MoveTo(p) => pb.move_to(p.x, p.y),
            PathSegment::LineTo(p) => pb.line_to(p.x, p.y),
            PathSegment::QuadTo(a, b) => pb.quad_to(a.x, a.y, b.x, b.y),
            PathSegment::CubicTo(a, b, c) => pb.cubic_to(a.x, a.y, b.x, b.y, c.x, c.y),
            PathSegment::Close => pb.close(),
        }
    }
}

fn tiny_skia_path_to_krilla(path: &tiny_skia::Path) -> Option<Path> {
    let mut pb = PathBuilder::new();
    append_tiny_skia_path(&mut pb, path);
    pb.finish()
}

fn usvg_paint_to_krilla(paint: &UsvgPaint) -> Option<krilla::paint::Paint> {
    match paint {
        UsvgPaint::Color(c) => Some(rgb::Color::new(c.red, c.green, c.blue).into()),
        UsvgPaint::LinearGradient(g) => {
            let t = g.transform();
            Some(
                LinearGradient {
                    x1: g.x1(),
                    y1: g.y1(),
                    x2: g.x2(),
                    y2: g.y2(),
                    transform: ts_to_krilla(t),
                    spread_method: spread(g.spread_method()),
                    stops: usvg_stops(g.stops()),
                    anti_alias: true,
                }
                .into(),
            )
        }
        UsvgPaint::RadialGradient(g) => {
            let t = g.transform();
            Some(
                RadialGradient {
                    fx: g.fx(),
                    fy: g.fy(),
                    fr: g.fr().get(),
                    cx: g.cx(),
                    cy: g.cy(),
                    cr: g.r().get(),
                    transform: ts_to_krilla(t),
                    spread_method: spread(g.spread_method()),
                    stops: usvg_stops(g.stops()),
                    anti_alias: true,
                }
                .into(),
            )
        }
        UsvgPaint::Pattern(_) => None,
    }
}

fn usvg_stops(stops: &[usvg::Stop]) -> Vec<Stop> {
    stops
        .iter()
        .map(|s| Stop {
            offset: NormalizedF32::new(s.offset().get()).unwrap_or(NormalizedF32::ZERO),
            color: rgb::Color::new(s.color().red, s.color().green, s.color().blue).into(),
            opacity: NormalizedF32::new(s.opacity().get()).unwrap_or(NormalizedF32::ONE),
        })
        .collect()
}

fn spread(s: usvg::SpreadMethod) -> SpreadMethod {
    match s {
        usvg::SpreadMethod::Pad => SpreadMethod::Pad,
        usvg::SpreadMethod::Reflect => SpreadMethod::Reflect,
        usvg::SpreadMethod::Repeat => SpreadMethod::Repeat,
    }
}

fn usvg_fill_rule(rule: usvg::FillRule) -> FillRule {
    match rule {
        usvg::FillRule::NonZero => FillRule::NonZero,
        usvg::FillRule::EvenOdd => FillRule::EvenOdd,
    }
}

fn draw_usvg_path(surface: &mut SurfaceExt, path: &usvg::Path) -> std::result::Result<(), String> {
    if !path.is_visible() {
        return Ok(());
    }
    let Some(ts) = tiny_skia_path_to_krilla(path.data()) else {
        return Ok(());
    };
    let fill = path.fill().and_then(|f| {
        usvg_paint_to_krilla(f.paint()).map(|paint| Fill {
            paint,
            opacity: opacity(f.opacity().get()),
            rule: usvg_fill_rule(f.rule()),
        })
    });
    let stroke = path.stroke().and_then(|s| {
        usvg_paint_to_krilla(s.paint()).map(|paint| Stroke {
            paint,
            width: s.width().get(),
            miter_limit: s.miterlimit().get(),
            line_cap: match s.linecap() {
                usvg::LineCap::Butt => LineCap::Butt,
                usvg::LineCap::Round => LineCap::Round,
                usvg::LineCap::Square => LineCap::Square,
            },
            line_join: match s.linejoin() {
                usvg::LineJoin::Miter | usvg::LineJoin::MiterClip => LineJoin::Miter,
                usvg::LineJoin::Round => LineJoin::Round,
                usvg::LineJoin::Bevel => LineJoin::Bevel,
            },
            opacity: opacity(s.opacity().get()),
            dash: s.dasharray().map(|list| StrokeDash {
                array: list.to_vec(),
                offset: s.dashoffset(),
            }),
        })
    });
    let stroke_first = matches!(path.paint_order(), usvg::PaintOrder::StrokeAndFill);
    if stroke_first {
        surface.raw.set_fill(None);
        surface.raw.set_stroke(stroke);
        if surface.raw.get_stroke().is_some() {
            surface.raw.draw_path(&ts);
        }
        surface.raw.set_fill(fill);
        surface.raw.set_stroke(None);
        if surface.raw.get_fill().is_some() {
            surface.raw.draw_path(&ts);
        }
    } else {
        surface.raw.set_fill(fill);
        surface.raw.set_stroke(stroke);
        surface.raw.draw_path(&ts);
    }
    Ok(())
}

/// Draws a usvg image node. krilla draws an image into `(0,0)..(w,h)` of the
/// current user space, which is exactly the image's own rectangle in its
/// parent group's user space: usvg wraps every image in a group carrying the
/// view box transform, which the walk has already applied.
fn draw_usvg_image(surface: &mut SurfaceExt, img: &usvg::Image) -> std::result::Result<(), String> {
    if !img.is_visible() {
        return Ok(());
    }
    let bbox = img.bounding_box();
    let mark = surface.depth;
    let result = match img.kind() {
        usvg::ImageKind::PNG(bytes) => draw_raster_bytes(surface, bytes, "PNG"),
        usvg::ImageKind::JPEG(bytes) => {
            match Image::from_jpeg(krilla::Data::from(bytes.as_ref().clone()), true) {
                Ok(image) => {
                    let (w, h) = image.size();
                    surface.raw.draw_image(image, image_size(w, h)?);
                    Ok(())
                }
                Err(e) => Err(format!("embedded JPEG could not be embedded: {e}")),
            }
        }
        usvg::ImageKind::GIF(bytes) => {
            let (w, h, rgba) = crate::svgembed::decode_gif(bytes)?;
            let image = Image::from_rgba8(rgba, w, h);
            surface.raw.draw_image(image, image_size(w, h)?);
            Ok(())
        }
        usvg::ImageKind::WEBP(bytes) => {
            let (w, h, rgba) = crate::svgembed::decode_webp(bytes)?;
            let image = Image::from_rgba8(rgba, w, h);
            surface.raw.draw_image(image, image_size(w, h)?);
            Ok(())
        }
        usvg::ImageKind::SVG(tree) => {
            // The inner tree's coordinates are its own size; usvg wraps the
            // image in a group whose transform maps that rectangle onto the
            // image's view box, which the walk has applied.
            let type_size = tree.size();
            let _ = (type_size, bbox);
            draw_group(surface, tree.root())
        }
    };
    surface.pop_to(mark);
    result
}

fn draw_raster_bytes(
    surface: &mut SurfaceExt,
    bytes: &[u8],
    what: &str,
) -> std::result::Result<(), String> {
    let pm = tiny_skia::Pixmap::decode_png(bytes)
        .map_err(|e| format!("embedded {what} image did not decode: {e}"))?;
    let (w, h) = (pm.width(), pm.height());
    let data = pm.take_demultiplied();
    let image = Image::from_rgba8(data, w, h);
    surface.raw.draw_image(image, image_size(w, h)?);
    Ok(())
}

/// Rasterises an SVG image into one bitmap for the PDF.
fn draw_svg_raster(
    surface: &mut SurfaceExt,
    prepared: &crate::svgembed::PreparedSvg,
    svg: &crate::SvgImage,
    scale: f64,
) -> std::result::Result<(), String> {
    let (w, h, data) = crate::svgembed::rasterise(prepared, scale)?;
    // resvg renders into a premultiplied tiny-skia pixmap; krilla takes
    // straight alpha.
    let image = Image::from_rgba8(crate::premul_to_straight(&data), w, h);
    let mark = surface.depth;
    // The raster covers the source's own rectangle; map that through the
    // placement and draw the pixels into it.
    let source_size = prepared.size();
    let place = svg.placement([source_size.0, source_size.1]);
    let [a, b, c, d, e, f] = place.as_coeffs();
    surface.push_transform(&Transform::from_row(
        a as f32, b as f32, c as f32, d as f32, e as f32, f as f32,
    ));
    surface.push_transform(&Transform::from_row(
        (source_size.0 / w as f64) as f32,
        0.0,
        0.0,
        (source_size.1 / h as f64) as f32,
        0.0,
        0.0,
    ));
    surface.raw.draw_image(image, image_size(w, h)?);
    surface.pop_to(mark);
    Ok(())
}
