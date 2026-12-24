//! Group 4: drawing.
//!
//! `Composer::draw_composed` takes any `piet::RenderContext`. Upstream draws into Cairo;
//! the port records into `ink_compose::scene::Scene`, a `RenderContext` that records
//! commands. So the upstream crate can also be drawn into ink's `Scene`: the commands it
//! records are compared with the port's command for command, and then the Scene is replayed
//! into Cairo and its pixels compared with the upstream crate drawn straight into Cairo.
//! The first comparison isolates the port's drawing code; the second adds a check of the
//! recorder itself.
//!
//! Upstream marks textured shapes other than lines and rough pen paths `unimplemented!()`;
//! those combinations are not exercised (see README).

mod common;

use common::cairo;
use common::{Rng, same_f64};
use ink_compose::penpath::{Element as InkElement, PenPath as InkPenPath, Segment as InkSegment};
use ink_compose::scene::Scene;
use ink_compose::shapes::{
    Arrow as InkArrow, CubicBezier as InkCubBez, Ellipse as InkEllipse, Line as InkLine,
    Polygon as InkPolygon, Polyline as InkPolyline, QuadraticBezier as InkQuadBez,
    Rectangle as InkRect,
};
use ink_compose::style::rough::RoughOptions as InkRough;
use ink_compose::style::rough::roughoptions::FillStyle as InkFillStyle;
use ink_compose::style::smooth::{
    LineCap as InkLineCap, LineStyle as InkLineStyle, SmoothOptions as InkSmooth,
};
use ink_compose::style::textured::{TexturedDotsDistribution as InkDistr, TexturedOptions as InkTextured};
use ink_compose::style::{Composer as InkComposer, PressureCurve as InkCurve, Style as InkStyle};
use ink_compose::transform::Transformable as InkTransformable;
use ink_compose::{Color as InkColor, Shape as InkShape, Transform as InkTransform};
use nalgebra as na;
use piet::RenderContext;
use rnote_compose::penpath::{Element as UpElement, PenPath as UpPenPath, Segment as UpSegment};
use rnote_compose::shapes::{
    Arrow as UpArrow, CubicBezier as UpCubBez, Ellipse as UpEllipse, Line as UpLine,
    Polygon as UpPolygon, Polyline as UpPolyline, QuadraticBezier as UpQuadBez,
    Rectangle as UpRect,
};
use rnote_compose::style::rough::RoughOptions as UpRough;
use rnote_compose::style::rough::roughoptions::FillStyle as UpFillStyle;
use rnote_compose::style::smooth::{
    LineCap as UpLineCap, LineStyle as UpLineStyle, SmoothOptions as UpSmooth,
};
use rnote_compose::style::textured::{TexturedDotsDistribution as UpDistr, TexturedOptions as UpTextured};
use rnote_compose::style::{Composer as UpComposer, PressureCurve as UpCurve, Style as UpStyle};
use rnote_compose::transform::Transformable as UpTransformable;
use rnote_compose::{Color as UpColor, Shape as UpShape, Transform as UpTransform};

/// A shared shape description; both crates' shapes are built from it.
#[derive(Clone, Debug)]
enum S {
    Line { start: [f64; 2], end: [f64; 2] },
    Arrow { start: [f64; 2], tip: [f64; 2] },
    Rect { start: [f64; 2], end: [f64; 2], angle: f64, center: [f64; 2] },
    Ellipse { radii: [f64; 2], angle: f64, center: [f64; 2] },
    QuadBez { start: [f64; 2], cp: [f64; 2], end: [f64; 2] },
    CubBez { start: [f64; 2], cp1: [f64; 2], cp2: [f64; 2], end: [f64; 2] },
    Polyline { start: [f64; 2], path: Vec<[f64; 2]> },
    Polygon { start: [f64; 2], path: Vec<[f64; 2]> },
}

fn v2(a: [f64; 2]) -> na::Vector2<f64> {
    na::vector![a[0], a[1]]
}

fn up_shape(s: &S) -> UpShape {
    match s {
        S::Line { start, end } => UpShape::Line(UpLine { start: v2(*start), end: v2(*end) }),
        S::Arrow { start, tip } => UpShape::Arrow(UpArrow { start: v2(*start), tip: v2(*tip) }),
        S::Rect { start, end, angle, center } => {
            let mut rect = UpRect::from_corners(v2(*start), v2(*end));
            rect.transform.rotate(*angle, na::point![v2(*center)[0], v2(*center)[1]]);
            UpShape::Rectangle(rect)
        }
        S::Ellipse { radii, angle, center } => {
            let mut t = UpTransform::new_w_isometry(na::Isometry2::new(v2(*center), 0.0));
            t.rotate(*angle, na::point![v2(*center)[0], v2(*center)[1]]);
            UpShape::Ellipse(UpEllipse { radii: v2(*radii), transform: t })
        }
        S::QuadBez { start, cp, end } => UpShape::QuadraticBezier(UpQuadBez {
            start: v2(*start), cp: v2(*cp), end: v2(*end),
        }),
        S::CubBez { start, cp1, cp2, end } => UpShape::CubicBezier(UpCubBez {
            start: v2(*start), cp1: v2(*cp1), cp2: v2(*cp2), end: v2(*end),
        }),
        S::Polyline { start, path } => UpShape::Polyline(UpPolyline {
            start: v2(*start), path: path.iter().map(|p| v2(*p)).collect(),
        }),
        S::Polygon { start, path } => UpShape::Polygon(UpPolygon {
            start: v2(*start), path: path.iter().map(|p| v2(*p)).collect(),
        }),
    }
}

fn ink_shape(s: &S) -> InkShape {
    match s {
        S::Line { start, end } => InkShape::Line(InkLine { start: v2(*start), end: v2(*end) }),
        S::Arrow { start, tip } => InkShape::Arrow(InkArrow { start: v2(*start), tip: v2(*tip) }),
        S::Rect { start, end, angle, center } => {
            let mut rect = InkRect::from_corners(v2(*start), v2(*end));
            rect.transform.rotate(*angle, na::point![v2(*center)[0], v2(*center)[1]]);
            InkShape::Rectangle(rect)
        }
        S::Ellipse { radii, angle, center } => {
            let mut t = InkTransform::new_w_isometry(na::Isometry2::new(v2(*center), 0.0));
            t.rotate(*angle, na::point![v2(*center)[0], v2(*center)[1]]);
            InkShape::Ellipse(InkEllipse { radii: v2(*radii), transform: t })
        }
        S::QuadBez { start, cp, end } => InkShape::QuadraticBezier(InkQuadBez {
            start: v2(*start), cp: v2(*cp), end: v2(*end),
        }),
        S::CubBez { start, cp1, cp2, end } => InkShape::CubicBezier(InkCubBez {
            start: v2(*start), cp1: v2(*cp1), cp2: v2(*cp2), end: v2(*end),
        }),
        S::Polyline { start, path } => InkShape::Polyline(InkPolyline {
            start: v2(*start), path: path.iter().map(|p| v2(*p)).collect(),
        }),
        S::Polygon { start, path } => InkShape::Polygon(InkPolygon {
            start: v2(*start), path: path.iter().map(|p| v2(*p)).collect(),
        }),
    }
}

/// Drawing through any RenderContext can be expressed once per crate as a trait so the
/// generic comparisons work for both Shape and PenPath.
trait UpDraw {
    fn draw<R: RenderContext>(&self, cx: &mut R, style: &UpStyle);
}
impl UpDraw for UpShape {
    fn draw<R: RenderContext>(&self, cx: &mut R, style: &UpStyle) {
        UpComposer::draw_composed(self, cx, style);
    }
}
impl UpDraw for UpPenPath {
    fn draw<R: RenderContext>(&self, cx: &mut R, style: &UpStyle) {
        UpComposer::draw_composed(self, cx, style);
    }
}

trait InkDraw {
    fn draw(&self, cx: &mut Scene, style: &InkStyle);
}
impl InkDraw for InkShape {
    fn draw(&self, cx: &mut Scene, style: &InkStyle) {
        InkComposer::draw_composed(self, cx, style);
    }
}
impl InkDraw for InkPenPath {
    fn draw(&self, cx: &mut Scene, style: &InkStyle) {
        InkComposer::draw_composed(self, cx, style);
    }
}

/// Compare the Scene the upstream crate records (drawing into our `Scene`; the trait method
/// is generic over the context) with the Scene the port records. Then, when `pixels` is
/// set, replay both Scenes into Cairo and compare the pixels; the upstream side also draws
/// directly into a third Cairo context, so the check is three-way:
///   upstream direct-Cairo  ==  upstream-into-Scene replayed  ==  port-into-Scene replayed.
fn compare(what: &str, up: &impl UpDraw, ink: &impl InkDraw, us: &UpStyle, is: &InkStyle, pixels: bool) {
    let mut up_scene = Scene::new();
    up.draw(&mut up_scene, us);
    let mut ink_scene = Scene::new();
    ink.draw(&mut ink_scene, is);

    if up_scene.cmds() != ink_scene.cmds() {
        let a = up_scene.cmds();
        let b = ink_scene.cmds();
        let at = a.iter().zip(b.iter()).position(|(x, y)| x != y).unwrap_or(a.len().min(b.len()));
        panic!(
            "{what}: first differing command at index {at} (upstream {} commands, ink {} commands)\n  upstream: {:?}\n  ink:      {:?}",
            a.len(), b.len(), a.get(at), b.get(at)
        );
    }

    if pixels {
        // Upstream drawn straight into Cairo.
        let s1 = cairo::new_surface(cairo::W, cairo::H);
        let cr1 = cairo::new_context(&s1);
        {
            let mut cx = cairo::render(&cr1);
            up.draw(&mut cx, us);
            cx.finish().unwrap();
        }
        let direct = cairo::pixels(&s1, cairo::W, cairo::H);

        // Upstream recorded then replayed: the recorder check.
        let s2 = cairo::new_surface(cairo::W, cairo::H);
        let cr2 = cairo::new_context(&s2);
        cairo::replay(&up_scene, &cr2);
        let replayed_up = cairo::pixels(&s2, cairo::W, cairo::H);
        cairo::same_pixels(&format!("{what}: upstream Cairo vs upstream Scene replay (recorder)"), &direct, &replayed_up, cairo::W);

        // Port recorded then replayed: the port must match upstream's pixels.
        let s3 = cairo::new_surface(cairo::W, cairo::H);
        let cr3 = cairo::new_context(&s3);
        cairo::replay(&ink_scene, &cr3);
        let replayed_ink = cairo::pixels(&s3, cairo::W, cairo::H);
        cairo::same_pixels(&format!("{what}: upstream Cairo vs port Scene replay"), &direct, &replayed_ink, cairo::W);
    }
}

fn rng_shape(rng: &mut Rng, n: usize) -> S {
    let p = |rng: &mut Rng| [rng.f64(20.0, 220.0), rng.f64(20.0, 160.0)];
    match n % 8 {
        0 => S::Line { start: p(rng), end: p(rng) },
        1 => S::Arrow { start: p(rng), tip: p(rng) },
        2 => S::Rect { start: p(rng), end: p(rng), angle: rng.f64(-1.5, 1.5), center: p(rng) },
        3 => S::Ellipse { radii: [rng.f64(2.0, 40.0), rng.f64(2.0, 40.0)], angle: rng.f64(-1.5, 1.5), center: p(rng) },
        4 => S::QuadBez { start: p(rng), cp: p(rng), end: p(rng) },
        5 => S::CubBez { start: p(rng), cp1: p(rng), cp2: p(rng), end: p(rng) },
        6 => S::Polyline { start: p(rng), path: (0..rng.range(1, 5)).map(|_| p(rng)).collect() },
        _ => S::Polygon { start: p(rng), path: (0..rng.range(1, 5)).map(|_| p(rng)).collect() },
    }
}

fn is_line(s: &S) -> bool {
    matches!(s, S::Line { .. })
}

/// The smooth options as the application makes them: the line style is changed through the
/// setter (which forces a rounded cap for dotted), then the cap through its setter (which
/// turns a dotted style solid if a straight cap is asked for). This mirrors
/// crates/rnote-ui/src/penssidebar/shaperpage.rs. A directly constructed dotted + straight
/// pair is not a state the app reaches, and its zero-length dash pattern makes Cairo reject
/// the stroke; `dotted_straight_direct_construction_matches` checks that both crates fail
/// identically if someone does construct it.
fn up_smooth_option(width: f64, line_style: UpLineStyle, cap: UpLineCap, curve: UpCurve, fill: bool) -> UpSmooth {
    let mut o = UpSmooth {
        stroke_width: width,
        stroke_color: Some(UpColor::BLACK),
        fill_color: if fill { Some(UpColor::new(0.8, 0.2, 0.2, 0.5)) } else { None },
        pressure_curve: curve,
        ..UpSmooth::default()
    };
    if line_style == UpLineStyle::Dotted && cap == UpLineCap::Straight {
        // The app path: changing to dotted forces rounded, changing to straight after
        // directly constructing dotted turns the style solid.
        o.line_style = UpLineStyle::Dotted;
        o.update_line_cap(UpLineCap::Straight);
    } else {
        o.update_line_style(line_style);
        o.update_line_cap(cap);
    }
    o
}

fn ink_smooth_option(width: f64, line_style: InkLineStyle, cap: InkLineCap, curve: InkCurve, fill: bool) -> InkSmooth {
    let mut o = InkSmooth {
        stroke_width: width,
        stroke_color: Some(InkColor::BLACK),
        fill_color: if fill { Some(InkColor::new(0.8, 0.2, 0.2, 0.5)) } else { None },
        pressure_curve: curve,
        ..InkSmooth::default()
    };
    if line_style == InkLineStyle::Dotted && cap == InkLineCap::Straight {
        o.line_style = InkLineStyle::Dotted;
        o.update_line_cap(InkLineCap::Straight);
    } else {
        o.update_line_style(line_style);
        o.update_line_cap(cap);
    }
    o
}

fn up_smooth_style(width: f64, line_style: UpLineStyle, cap: UpLineCap, curve: UpCurve, fill: bool) -> UpStyle {
    UpStyle::Smooth(up_smooth_option(width, line_style, cap, curve, fill))
}

fn ink_smooth_style(width: f64, line_style: InkLineStyle, cap: InkLineCap, curve: InkCurve, fill: bool) -> InkStyle {
    InkStyle::Smooth(ink_smooth_option(width, line_style, cap, curve, fill))
}

const UP_LINE_STYLES: [UpLineStyle; 5] = [
    UpLineStyle::Solid, UpLineStyle::Dotted, UpLineStyle::DashedNarrow,
    UpLineStyle::DashedEquidistant, UpLineStyle::DashedWide,
];
const INK_LINE_STYLES: [InkLineStyle; 5] = [
    InkLineStyle::Solid, InkLineStyle::Dotted, InkLineStyle::DashedNarrow,
    InkLineStyle::DashedEquidistant, InkLineStyle::DashedWide,
];
const UP_CAPS: [UpLineCap; 2] = [UpLineCap::Straight, UpLineCap::Rounded];
const INK_CAPS: [InkLineCap; 2] = [InkLineCap::Straight, InkLineCap::Rounded];
const UP_CURVES: [UpCurve; 6] = [UpCurve::Const, UpCurve::Linear, UpCurve::Sqrt, UpCurve::Cbrt, UpCurve::Pow2, UpCurve::Pow3];
const INK_CURVES: [InkCurve; 6] = [InkCurve::Const, InkCurve::Linear, InkCurve::Sqrt, InkCurve::Cbrt, InkCurve::Pow2, InkCurve::Pow3];
const UP_FILLS: [UpFillStyle; 7] = [
    UpFillStyle::Solid, UpFillStyle::Hachure, UpFillStyle::ZigZag, UpFillStyle::ZigZagLine,
    UpFillStyle::Crosshatch, UpFillStyle::Dots, UpFillStyle::Dashed,
];
const INK_FILLS: [InkFillStyle; 7] = [
    InkFillStyle::Solid, InkFillStyle::Hachure, InkFillStyle::ZigZag, InkFillStyle::ZigZagLine,
    InkFillStyle::Crosshatch, InkFillStyle::Dots, InkFillStyle::Dashed,
];
const UP_DISTR: [UpDistr; 4] = [
    UpDistr::Uniform, UpDistr::Normal, UpDistr::Exponential, UpDistr::ReverseExponential,
];
const INK_DISTR: [InkDistr; 4] = [
    InkDistr::Uniform, InkDistr::Normal, InkDistr::Exponential, InkDistr::ReverseExponential,
];

/// Seeds including ones above 2^53 and the extremes.
const SEEDS: [Option<u64>; 8] = [
    None,
    Some(0),
    Some(1),
    Some(42),
    Some((1u64 << 53) + 1),
    Some(0x8000_0000_0000_0001),
    Some(0x0123_4567_89ab_cdef),
    Some(u64::MAX),
];

#[test]
fn smooth_shapes_match_all_styles_caps_and_curves() {
    let mut rng = Rng::new(0x1111_2222_3333_4444);
    let mut cmd_cases = 0usize;
    let mut pixel_cases = 0usize;
    let shapes: Vec<S> = (0..8).map(|n| rng_shape(&mut rng, n)).collect();
    for (si, s) in shapes.iter().enumerate() {
        let up = up_shape(s);
        let ink = ink_shape(s);
        for (li, (uls, ils)) in UP_LINE_STYLES.iter().zip(INK_LINE_STYLES.iter()).enumerate() {
            for (ci, (uc, ic)) in UP_CAPS.iter().zip(INK_CAPS.iter()).enumerate() {
                for (ki, (uk, ik)) in UP_CURVES.iter().zip(INK_CURVES.iter()).enumerate() {
                    for fill in [false, true] {
                        let width = 3.0 + (ki as f64) * 0.7;
                        let us = up_smooth_style(width, *uls, *uc, *uk, fill);
                        let is = ink_smooth_style(width, *ils, *ic, *ik, fill);
                        let what = format!("smooth shape{si} line_style{li} cap{ci} curve{ki} fill{fill}");
                        let pixels = si < 2 || ((li + ci + ki) % 7 == 0);
                        compare(&what, &up, &ink, &us, &is, pixels);
                        cmd_cases += 1;
                        if pixels {
                            pixel_cases += 1;
                        }
                    }
                }
            }
        }
    }
    eprintln!("smooth shapes: {cmd_cases} command comparisons, {pixel_cases} pixel comparisons");
}

#[test]
fn smooth_pen_paths_match_all_curves_styles_caps() {
    let mut rng = Rng::new(0x2222_3333_4444_5555);
    let mut paths: Vec<(UpPenPath, InkPenPath)> = Vec::new();
    for i in 0..6 {
        let n = 2 + i % 5;
        let mut up_segs = Vec::new();
        let mut ink_segs = Vec::new();
        let mut x = rng.f64(30.0, 90.0);
        let mut y = rng.f64(30.0, 90.0);
        let start_up = UpElement::new(na::vector![x, y], rng.f64(0.0, 1.0));
        let start_ink = InkElement::new(na::vector![x, y], start_up.pressure);
        for k in 0..n {
            x += rng.f64(-30.0, 30.0);
            y += rng.f64(-30.0, 30.0);
            let p = rng.f64(0.0, 1.0);
            match k % 3 {
                0 => {
                    up_segs.push(UpSegment::LineTo { end: UpElement::new(na::vector![x, y], p) });
                    ink_segs.push(InkSegment::LineTo { end: InkElement::new(na::vector![x, y], p) });
                }
                1 => {
                    let cp = na::vector![x + rng.f64(-20.0, 20.0), y + rng.f64(-20.0, 20.0)];
                    up_segs.push(UpSegment::QuadBezTo { cp, end: UpElement::new(na::vector![x, y], p) });
                    ink_segs.push(InkSegment::QuadBezTo { cp, end: InkElement::new(na::vector![x, y], p) });
                }
                _ => {
                    let cp1 = na::vector![x + rng.f64(-20.0, 20.0), y + rng.f64(-20.0, 20.0)];
                    let cp2 = na::vector![x + rng.f64(-20.0, 20.0), y + rng.f64(-20.0, 20.0)];
                    up_segs.push(UpSegment::CubBezTo { cp1, cp2, end: UpElement::new(na::vector![x, y], p) });
                    ink_segs.push(InkSegment::CubBezTo { cp1, cp2, end: InkElement::new(na::vector![x, y], p) });
                }
            }
        }
        paths.push((UpPenPath::new_w_segments(start_up, up_segs), InkPenPath::new_w_segments(start_ink, ink_segs)));
    }
    // A single-element path: the dot case.
    paths.push((
        UpPenPath::new(UpElement::new(na::vector![60.0, 60.0], 0.7)),
        InkPenPath::new(InkElement::new(na::vector![60.0, 60.0], 0.7)),
    ));

    let mut cmd_cases = 0usize;
    let mut pixel_cases = 0usize;
    for (pi, (up, ink)) in paths.iter().enumerate() {
        for (ki, (uk, ik)) in UP_CURVES.iter().zip(INK_CURVES.iter()).enumerate() {
            for width in [1.0, 2.0, 5.5] {
                for fill in [false, true] {
                    let (uls, ils) = (&UP_LINE_STYLES[ki % 5], &INK_LINE_STYLES[ki % 5]);
                    let (uc, ic) = (&UP_CAPS[(ki + pi) % 2], &INK_CAPS[(ki + pi) % 2]);
                    let us = up_smooth_style(width, *uls, *uc, *uk, fill);
                    let is = ink_smooth_style(width, *ils, *ic, *ik, fill);
                    let what = format!("smooth penpath{pi} curve{ki} width{width} fill{fill}");
                    let pixels = pi == 0 || pi == paths.len() - 1 || (ki % 3 == 0 && fill);
                    compare(&what, up, ink, &us, &is, pixels);
                    cmd_cases += 1;
                    if pixels {
                        pixel_cases += 1;
                    }
                }
            }
        }
    }
    eprintln!("smooth pen paths: {cmd_cases} command comparisons, {pixel_cases} pixel comparisons");
}

#[test]
fn rough_shapes_match_all_fill_styles_and_seeds() {
    let mut rng = Rng::new(0x3333_4444_5555_6666);
    let shapes: Vec<S> = (0..7).map(|n| rng_shape(&mut rng, n)).collect();
    let mut cmd_cases = 0usize;
    let mut pixel_cases = 0usize;
    for (si, s) in shapes.iter().enumerate() {
        let up = up_shape(s);
        let ink = ink_shape(s);
        for (fi, (ufs, ifs)) in UP_FILLS.iter().zip(INK_FILLS.iter()).enumerate() {
            for (di, seed) in SEEDS.iter().enumerate() {
                let us = UpStyle::Rough(UpRough {
                    stroke_color: Some(UpColor::BLACK),
                    fill_color: Some(UpColor::new(0.2, 0.5, 0.8, 0.6)),
                    fill_style: *ufs,
                    hachure_angle: -0.715585,
                    seed: *seed,
                    ..UpRough::default()
                });
                let is = InkStyle::Rough(InkRough {
                    stroke_color: Some(InkColor::BLACK),
                    fill_color: Some(InkColor::new(0.2, 0.5, 0.8, 0.6)),
                    fill_style: *ifs,
                    hachure_angle: -0.715585,
                    seed: *seed,
                    ..InkRough::default()
                });
                let what = format!("rough shape{si} fill{fi} seed#{di} ({seed:?})");
                let pixels = (seed.is_some() && di <= 5) || (fi + si) % 3 == 0;
                compare(&what, &up, &ink, &us, &is, pixels);
                cmd_cases += 1;
                if pixels {
                    pixel_cases += 1;
                }
            }
        }
    }
    // Varying width and hachure angle too.
    let s = &shapes[2];
    let up = up_shape(s);
    let ink = ink_shape(s);
    for width in [1.0, 2.4, 7.0] {
        for angle in [-1.5, 0.0, 0.7, 2.9] {
            for seed in [None, Some(9), Some((1u64 << 53) + 7)] {
                let us = UpStyle::Rough(UpRough {
                    stroke_width: width, hachure_angle: angle, seed,
                    fill_color: Some(UpColor::new(0.2, 0.5, 0.8, 0.6)),
                    ..UpRough::default()
                });
                let is = InkStyle::Rough(InkRough {
                    stroke_width: width, hachure_angle: angle, seed,
                    fill_color: Some(InkColor::new(0.2, 0.5, 0.8, 0.6)),
                    ..InkRough::default()
                });
                let what = format!("rough width{width} angle{angle} seed{seed:?}");
                compare(&what, &up, &ink, &us, &is, width == 2.4 && angle == 0.7);
                cmd_cases += 1;
            }
        }
    }
    eprintln!("rough shapes: {cmd_cases} command comparisons, {pixel_cases} pixel comparisons");
}

#[test]
fn textured_lines_match_all_distributions_and_seeds() {
    // Textured drawing is implemented for lines only upstream (shapes other than lines and
    // pen paths are `unimplemented!()`).
    let mut rng = Rng::new(0x4444_5555_6666_7777);
    let mut cmd_cases = 0usize;
    let mut pixel_cases = 0usize;
    for i in 0..6 {
        let s = S::Line {
            start: [rng.f64(20.0, 120.0), rng.f64(20.0, 120.0)],
            end: [rng.f64(120.0, 220.0), rng.f64(60.0, 160.0)],
        };
        let up = up_shape(&s);
        let ink = ink_shape(&s);
        for (di, (ud, id)) in UP_DISTR.iter().zip(INK_DISTR.iter()).enumerate() {
            for (si, seed) in SEEDS.iter().enumerate() {
                // `seed: None` seeds the RNG from entropy on both crates (`from_rng(rand::rng())`),
                // so two drawings with no seed cannot be equal by design. Skipped here; the
                // fixed seeds below cover the drawing code.
                let Some(seed) = seed else { continue };
                for width in [2.0, 6.0] {
                    let us = UpStyle::Textured(UpTextured {
                        seed: Some(*seed),
                        stroke_width: width,
                        stroke_color: Some(UpColor::BLACK),
                        density: 5.0,
                        distribution: *ud,
                        pressure_curve: UpCurve::Linear,
                    });
                    let is = InkStyle::Textured(InkTextured {
                        seed: Some(*seed),
                        stroke_width: width,
                        stroke_color: Some(InkColor::BLACK),
                        density: 5.0,
                        distribution: *id,
                        pressure_curve: InkCurve::Linear,
                    });
                    let what = format!("textured line{i} distr{di} seed#{si} width{width}");
                    let pixels = (si % 2 == 0) || i == 0;
                    compare(&what, &up, &ink, &us, &is, pixels);
                    cmd_cases += 1;
                    if pixels {
                        pixel_cases += 1;
                    }
                }
            }
        }
    }
    // density extremes
    let s = S::Line { start: [20.0, 40.0], end: [220.0, 140.0] };
    let up = up_shape(&s);
    let ink = ink_shape(&s);
    for density in [0.1, 1.0, 50.0, 100.0] {
        for (ud, id) in UP_DISTR.iter().zip(INK_DISTR.iter()) {
            let us = UpStyle::Textured(UpTextured { seed: Some(3), density, distribution: *ud, ..UpTextured::default() });
            let is = InkStyle::Textured(InkTextured { seed: Some(3), density, distribution: *id, ..InkTextured::default() });
            let what = format!("textured density{density}");
            compare(&what, &up, &ink, &us, &is, density == 50.0);
            cmd_cases += 1;
        }
    }
    eprintln!("textured lines: {cmd_cases} command comparisons, {pixel_cases} pixel comparisons");
}

#[test]
fn scene_recorder_replays_to_the_same_pixels() {
    // The recorder check run unconditionally: the upstream crate draws a shape into our
    // `Scene` (it accepts any RenderContext), the Scene is replayed into Cairo, and the
    // result is compared with the upstream crate drawn straight into Cairo. Smooth and
    // rough are both checked, and the port's Scene is checked the same way.
    let mut rng = Rng::new(0x5555_6666_7777_8888);
    let mut cases = 0;
    for n in 0..8 {
        let s = rng_shape(&mut rng, n);
        let up = up_shape(&s);
        let ink = ink_shape(&s);

        // Smooth with dashes and rounded caps.
        let us = up_smooth_style(3.5, UpLineStyle::DashedNarrow, UpLineCap::Rounded, UpCurve::Linear, true);
        let is = ink_smooth_style(3.5, InkLineStyle::DashedNarrow, InkLineCap::Rounded, InkCurve::Linear, true);
        let s1 = cairo::new_surface(cairo::W, cairo::H);
        let cr1 = cairo::new_context(&s1);
        {
            let mut cx = cairo::render(&cr1);
            up.draw(&mut cx, &us);
            cx.finish().unwrap();
        }
        let direct = cairo::pixels(&s1, cairo::W, cairo::H);
        let mut up_scene = Scene::new();
        up.draw(&mut up_scene, &us);
        let s2 = cairo::new_surface(cairo::W, cairo::H);
        let cr2 = cairo::new_context(&s2);
        cairo::replay(&up_scene, &cr2);
        let replayed = cairo::pixels(&s2, cairo::W, cairo::H);
        cairo::same_pixels(&format!("recorder smooth shape{n}"), &direct, &replayed, cairo::W);
        let mut ink_scene = Scene::new();
        ink.draw(&mut ink_scene, &is);
        let s3 = cairo::new_surface(cairo::W, cairo::H);
        let cr3 = cairo::new_context(&s3);
        cairo::replay(&ink_scene, &cr3);
        let replayed_ink = cairo::pixels(&s3, cairo::W, cairo::H);
        cairo::same_pixels(&format!("port smooth shape{n}"), &direct, &replayed_ink, cairo::W);
        cases += 1;

        // Rough with a fixed seed and a fill.
        let rs = UpStyle::Rough(UpRough {
            seed: Some(13),
            fill_color: Some(UpColor::new(0.2, 0.5, 0.8, 0.6)),
            ..UpRough::default()
        });
        let ris = InkStyle::Rough(InkRough {
            seed: Some(13),
            fill_color: Some(InkColor::new(0.2, 0.5, 0.8, 0.6)),
            ..InkRough::default()
        });
        let s1 = cairo::new_surface(cairo::W, cairo::H);
        let cr1 = cairo::new_context(&s1);
        {
            let mut cx = cairo::render(&cr1);
            up.draw(&mut cx, &rs);
            cx.finish().unwrap();
        }
        let direct = cairo::pixels(&s1, cairo::W, cairo::H);
        let mut up_scene = Scene::new();
        up.draw(&mut up_scene, &rs);
        let s2 = cairo::new_surface(cairo::W, cairo::H);
        let cr2 = cairo::new_context(&s2);
        cairo::replay(&up_scene, &cr2);
        let replayed = cairo::pixels(&s2, cairo::W, cairo::H);
        cairo::same_pixels(&format!("recorder rough shape{n}"), &direct, &replayed, cairo::W);
        let mut ink_scene = Scene::new();
        ink.draw(&mut ink_scene, &ris);
        let s3 = cairo::new_surface(cairo::W, cairo::H);
        let cr3 = cairo::new_context(&s3);
        cairo::replay(&ink_scene, &cr3);
        let replayed_ink = cairo::pixels(&s3, cairo::W, cairo::H);
        cairo::same_pixels(&format!("port rough shape{n}"), &direct, &replayed_ink, cairo::W);
        cases += 1;

        if is_line(&s) {
            // Textured for lines.
            let ts = UpStyle::Textured(UpTextured { seed: Some((1u64 << 53) + 3), ..UpTextured::default() });
            let tis = InkStyle::Textured(InkTextured { seed: Some((1u64 << 53) + 3), ..InkTextured::default() });
            let s1 = cairo::new_surface(cairo::W, cairo::H);
            let cr1 = cairo::new_context(&s1);
            {
                let mut cx = cairo::render(&cr1);
                up.draw(&mut cx, &ts);
                cx.finish().unwrap();
            }
            let direct = cairo::pixels(&s1, cairo::W, cairo::H);
            let mut ink_scene = Scene::new();
            ink.draw(&mut ink_scene, &tis);
            let s3 = cairo::new_surface(cairo::W, cairo::H);
            let cr3 = cairo::new_context(&s3);
            cairo::replay(&ink_scene, &cr3);
            let replayed_ink = cairo::pixels(&s3, cairo::W, cairo::H);
            cairo::same_pixels(&format!("port textured line{n}"), &direct, &replayed_ink, cairo::W);
            cases += 1;
        }
    }
    eprintln!("scene recorder replay: {cases} pixel comparisons");
}

#[test]
fn pressure_curves_apply_identically_below_and_above_one() {
    // PressureCurve::apply is a bare formula; compare it across [0,1] and odd inputs.
    let mut rng = Rng::new(0x6666_7777);
    for (uk, ik) in UP_CURVES.iter().zip(INK_CURVES.iter()) {
        let mut pts = vec![0.0, 1.0, 0.5, 0.25, 1e-12, -0.0];
        for _ in 0..50 {
            pts.push(rng.f64(0.0, 1.0));
        }
        for &p in &pts {
            for w in [0.0, 2.0, 3.0, 12.5] {
                same_f64(
                    &format!("curve {uk:?} width {w} pressure {p}"),
                    uk.apply(w, p),
                    ik.apply(w, p),
                );
            }
        }
    }
}

#[test]
fn smooth_option_setters_and_serialization_match() {
    // Every line style x cap x width through the setters: the resulting options (including
    // the dashed pattern and the forced cap/style changes) must match, and serialize the
    // same.
    for (uls, ils) in UP_LINE_STYLES.iter().zip(INK_LINE_STYLES.iter()) {
        for (uc, ic) in UP_CAPS.iter().zip(INK_CAPS.iter()) {
            for width in [0.5, 2.0, 4.25] {
                let u = up_smooth_option(width, *uls, *uc, UpCurve::Linear, false);
                let i = ink_smooth_option(width, *ils, *ic, InkCurve::Linear, false);
                let what = format!("options {uls:?} {uc:?} width {width}");
                common::same_json(&what, &u, &i);
                let a = format!("{:?}", u.piet_stroke_style);
                let b = format!("{:?}", i.piet_stroke_style);
                common::same_debug(&format!("{what} piet_stroke_style"), &a, &b);
            }
        }
    }
}

#[test]
fn dotted_straight_direct_construction_behaves_identically() {
    // Constructing SmoothOptions directly with Dotted + Straight (which the app never does:
    // it keeps dotted rounded) computes a zero-length dash pattern on both crates. Cairo
    // rejects it when stroking. Both crates must agree on both the options and the failure.
    let mut uo = UpSmooth {
        stroke_width: 3.0,
        line_style: UpLineStyle::Dotted,
        line_cap: UpLineCap::Straight,
        ..UpSmooth::default()
    };
    uo.update_piet_stroke_style();
    let mut io = InkSmooth {
        stroke_width: 3.0,
        line_style: InkLineStyle::Dotted,
        line_cap: InkLineCap::Straight,
        ..InkSmooth::default()
    };
    io.update_piet_stroke_style();
    common::same_json("dotted straight options", &uo, &io);
    common::same_debug(
        "dotted straight stroke style",
        &format!("{:?}", uo.piet_stroke_style),
        &format!("{:?}", io.piet_stroke_style),
    );

    let s = S::Line { start: [20.0, 30.0], end: [180.0, 120.0] };
    let up = up_shape(&s);
    let ink = ink_shape(&s);
    let us = UpStyle::Smooth(uo);
    let is = InkStyle::Smooth(io);

    // Upstream: Serve the same failing behaviour. `CairoRenderContext::stroke_styled` panics
    // when Cairo returns an error; catch it on both sides and compare the error text.
    let up_res = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let surface = cairo::new_surface(cairo::W, cairo::H);
        let cr = cairo::new_context(&surface);
        let mut cx = cairo::render(&cr);
        up.draw(&mut cx, &us);
        cx.finish().unwrap();
    }));
    let ink_res = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let mut scene = Scene::new();
        ink.draw(&mut scene, &is);
        // Replaying the recorded dash pattern into Cairo fails too.
        let surface = cairo::new_surface(cairo::W, cairo::H);
        let cr = cairo::new_context(&surface);
        cairo::replay(&scene, &cr);
    }));
    match (up_res, ink_res) {
        (Err(u), Err(k)) => {
            let u = common::panic_message(u);
            let k = common::panic_message(k);
            common::same("dotted straight panic", &u, &k);
            eprintln!("dotted + straight directly constructed: both panic with '{u}' (upstream Cairo); Scene replay path: '{k}'");
        }
        (Ok(_), Ok(())) => {}
        other => panic!("dotted straight: only one side failed: {other:?}"),
    }
}

#[test]
fn unimplemented_combinations_match() {
    // Upstream marks two combinations `unimplemented!()`: textured shapes other than lines
    // (Arrow and the rest) and rough pen paths. These are skipped by the tests above; this
    // test records that both crates panic on them rather than one side drawing something.
    let mut rng = Rng::new(0x8888_9999);
    let mut cases = 0;
    // Textured, shape kinds other than Line.
    for n in 1..8 {
        let s = rng_shape(&mut rng, n);
        if is_line(&s) {
            continue;
        }
        let up = up_shape(&s);
        let ink = ink_shape(&s);
        let us = UpStyle::Textured(UpTextured { seed: Some(1), ..UpTextured::default() });
        let is = InkStyle::Textured(InkTextured { seed: Some(1), ..InkTextured::default() });
        let up_res = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            let mut sc = Scene::new();
            up.draw(&mut sc, &us);
        }));
        let ink_res = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            let mut sc = Scene::new();
            ink.draw(&mut sc, &is);
        }));
        match (up_res, ink_res) {
            (Err(u), Err(k)) => {
                common::same(
                    &format!("textured shape{n} unimplemented"),
                    &common::panic_message(u),
                    &common::panic_message(k),
                );
            }
            _ => panic!("textured shape{n}: one side did not panic as upstream does"),
        }
        cases += 1;
    }
    // Rough: PenPath draw_composed and composed_bounds are `unimplemented!()` upstream.
    let up_path = UpPenPath::new(UpElement::new(na::vector![0.0, 0.0], 0.5));
    let ink_path = InkPenPath::new(InkElement::new(na::vector![0.0, 0.0], 0.5));
    let us = UpStyle::Rough(UpRough::default());
    let is = InkStyle::Rough(InkRough::default());
    let up_res = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let mut sc = Scene::new();
        up_path.draw(&mut sc, &us);
    }));
    let ink_res = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let mut sc = Scene::new();
        ink_path.draw(&mut sc, &is);
    }));
    match (up_res, ink_res) {
        (Err(u), Err(k)) => common::same(
            "rough pen path draw unimplemented",
            &common::panic_message(u),
            &common::panic_message(k),
        ),
        other => panic!("rough pen path draw: panics differ: {other:?}"),
    }
    cases += 1;
    let up_cb = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| UpComposer::composed_bounds(&up_path, &us)));
    let ink_cb = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| InkComposer::composed_bounds(&ink_path, &is)));
    match (up_cb, ink_cb) {
        (Err(u), Err(k)) => common::same(
            "rough pen path composed_bounds unimplemented",
            &common::panic_message(u),
            &common::panic_message(k),
        ),
        other => panic!("rough pen path composed_bounds: panics differ: {other:?}"),
    }
    cases += 1;
    eprintln!("unimplemented combinations checked: {cases}");
}
