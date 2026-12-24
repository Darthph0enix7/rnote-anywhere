//! Group 2: all 13 shape builders on identical event sequences, under every constraint
//! setting.
//!
//! Constraint resolution upstream enumerates the enabled ratios from a `HashSet`, so when two
//! ratios are exactly equally distant from the requested point the winner is unspecified
//! (and can differ between runs, platforms and hash seeds). The cases here never ask for a
//! constrained vector that is equally served by two enabled ratios: the input generator
//! rejects such candidates by checking the distances with the same ratio math, so every
//! comparison is meaningful. A separate test records that exact ties do exist and can differ.

mod common;

use common::cairo;
use common::{Rng, same};
use ink_compose::builders::buildable::{
    Buildable as InkBuildable, BuilderCreator as InkBuilderCreator, BuilderProgress as InkProgress,
};
use ink_compose::builders::{
    ArrowBuilder as InkArrow, CoordSystem2DBuilder as InkCs2, CoordSystem3DBuilder as InkCs3,
    CubBezBuilder as InkCubBez, EllipseBuilder as InkEllipse, FociEllipseBuilder as InkFoci,
    GridBuilder as InkGrid, LineBuilder as InkLine, PolygonBuilder as InkPoly, PolylineBuilder as InkPolyline,
    QuadBezBuilder as InkQuadBez, QuadrantCoordSystem2DBuilder as InkQuadCs, RectangleBuilder as InkRect,
};
use ink_compose::constraints::ConstraintRatio as InkRatio;
use ink_compose::penpath::Element as InkElement;
use ink_compose::scene::Scene;
use ink_compose::style::smooth::SmoothOptions as InkSmooth;
use ink_compose::time::Instant as InkInstant;
use ink_compose::{
    Constraints as InkConstraints, PenEvent as InkPenEvent, Shape as InkShape,
    Style as InkStyle,
};
use nalgebra as na;
use piet::RenderContext;
use rnote_compose::builders::buildable::{
    Buildable as UpBuildable, BuilderCreator as UpBuilderCreator, BuilderProgress as UpProgress,
};
use rnote_compose::builders::{
    ArrowBuilder as UpArrow, CoordSystem2DBuilder as UpCs2, CoordSystem3DBuilder as UpCs3,
    CubBezBuilder as UpCubBez, EllipseBuilder as UpEllipse, FociEllipseBuilder as UpFoci,
    GridBuilder as UpGrid, LineBuilder as UpLine, PolygonBuilder as UpPoly,
    PolylineBuilder as UpPolyline, QuadBezBuilder as UpQuadBez,
    QuadrantCoordSystem2DBuilder as UpQuadCs, RectangleBuilder as UpRect,
};
use rnote_compose::constraints::ConstraintRatio as UpRatio;
use rnote_compose::penpath::Element as UpElement;
use rnote_compose::style::smooth::SmoothOptions as UpSmooth;
use rnote_compose::{
    Constraints as UpConstraints, PenEvent as UpPenEvent,
    Shape as UpShape, Style as UpStyle,
};
use std::collections::HashSet;

/// One input step. Only kinds the shape builders distinguish are used: Down, Up,
/// Proximity, Key(Escape), Cancel.
#[derive(Clone, Debug)]
enum Input {
    Down(f64, f64),
    Up(f64, f64),
    Proximity(f64, f64),
    Escape,
    Cancel,
}

impl Input {
    fn up(&self) -> UpPenEvent {
        let el = |x: f64, y: f64| UpElement::new(na::vector![x, y], 0.5);
        match *self {
            Input::Down(x, y) => UpPenEvent::Down { element: el(x, y), modifier_keys: HashSet::new() },
            Input::Up(x, y) => UpPenEvent::Up { element: el(x, y), modifier_keys: HashSet::new() },
            Input::Proximity(x, y) => UpPenEvent::Proximity { element: el(x, y), modifier_keys: HashSet::new() },
            Input::Escape => UpPenEvent::KeyPressed {
                keyboard_key: rnote_compose::penevent::KeyboardKey::Escape,
                modifier_keys: HashSet::new(),
            },
            Input::Cancel => UpPenEvent::Cancel,
        }
    }

    fn ink(&self) -> InkPenEvent {
        let el = |x: f64, y: f64| InkElement::new(na::vector![x, y], 0.5);
        match *self {
            Input::Down(x, y) => InkPenEvent::Down { element: el(x, y), modifier_keys: HashSet::new() },
            Input::Up(x, y) => InkPenEvent::Up { element: el(x, y), modifier_keys: HashSet::new() },
            Input::Proximity(x, y) => InkPenEvent::Proximity { element: el(x, y), modifier_keys: HashSet::new() },
            Input::Escape => InkPenEvent::KeyPressed {
                keyboard_key: ink_compose::penevent::KeyboardKey::Escape,
                modifier_keys: HashSet::new(),
            },
            Input::Cancel => InkPenEvent::Cancel,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq)]
enum Ratio {
    None,
    Horizontal,
    Vertical,
    OneToOne,
    ThreeToTwo,
    Golden,
    Combined,
}

const RATIOS: [Ratio; 7] = [
    Ratio::None,
    Ratio::Horizontal,
    Ratio::Vertical,
    Ratio::OneToOne,
    Ratio::ThreeToTwo,
    Ratio::Golden,
    Ratio::Combined,
];

fn up_constraints(r: Ratio) -> UpConstraints {
    let mut ratios = HashSet::new();
    match r {
        Ratio::None => {}
        Ratio::Horizontal => { ratios.insert(UpRatio::Horizontal); }
        Ratio::Vertical => { ratios.insert(UpRatio::Vertical); }
        Ratio::OneToOne => { ratios.insert(UpRatio::OneToOne); }
        Ratio::ThreeToTwo => { ratios.insert(UpRatio::ThreeToTwo); }
        Ratio::Golden => { ratios.insert(UpRatio::Golden); }
        Ratio::Combined => {
            ratios.insert(UpRatio::Horizontal);
            ratios.insert(UpRatio::Vertical);
            ratios.insert(UpRatio::OneToOne);
            ratios.insert(UpRatio::ThreeToTwo);
            ratios.insert(UpRatio::Golden);
        }
    }
    UpConstraints { enabled: r != Ratio::None, ratios }
}

fn ink_constraints(r: Ratio) -> InkConstraints {
    let mut ratios = HashSet::new();
    match r {
        Ratio::None => {}
        Ratio::Horizontal => { ratios.insert(InkRatio::Horizontal); }
        Ratio::Vertical => { ratios.insert(InkRatio::Vertical); }
        Ratio::OneToOne => { ratios.insert(InkRatio::OneToOne); }
        Ratio::ThreeToTwo => { ratios.insert(InkRatio::ThreeToTwo); }
        Ratio::Golden => { ratios.insert(InkRatio::Golden); }
        Ratio::Combined => {
            ratios.insert(InkRatio::Horizontal);
            ratios.insert(InkRatio::Vertical);
            ratios.insert(InkRatio::OneToOne);
            ratios.insert(InkRatio::ThreeToTwo);
            ratios.insert(InkRatio::Golden);
        }
    }
    InkConstraints { enabled: r != Ratio::None, ratios }
}

/// Whether `pos` would tie (within 1e-9) for the enabled ratios. The builders add
/// Horizontal and Vertical themselves for some shapes, so those are included when
/// `always_hv` is set: the combined check is done on the union.
/// Whether `pos` would tie (within 1e-9) for the enabled ratios: two enabled ratios give
/// different constrained vectors at the same distance from the requested point. The
/// builders add Horizontal and Vertical themselves for some shapes, so those are included
/// when `always_hv` is set.
fn ties(r: Ratio, dx: f64, dy: f64, always_hv: bool) -> bool {
    let candidates = constrained_variants(r, dx, dy, always_hv);
    let n = candidates.len();
    let v = na::vector![dx, dy];
    for i in 0..n {
        for j in (i + 1)..n {
            let di = (candidates[i] - v).norm();
            let dj = (candidates[j] - v).norm();
            if (di - dj).abs() < 1e-9 && (candidates[i] - candidates[j]).norm() > 0.0 {
                return true;
            }
        }
    }
    false
}

fn constrained_variants(r: Ratio, dx: f64, dy: f64, always_hv: bool) -> Vec<na::Vector2<f64>> {
    let mut out = Vec::new();
    let push_ratio = |rr: Ratio, out: &mut Vec<na::Vector2<f64>>| {
        match rr {
            Ratio::None => {}
            Ratio::Horizontal => out.push(na::vector![dx, 0.0]),
            Ratio::Vertical => out.push(na::vector![0.0, dy]),
            Ratio::OneToOne => out.push(if dx.abs() > dy.abs() {
                na::vector![dx, dx.abs() * dy.signum()]
            } else {
                na::vector![dy.abs() * dx.signum(), dy]
            }),
            Ratio::ThreeToTwo => out.push(if dx.abs() > dy.abs() {
                na::vector![dx, (dx / 1.5).abs() * dy.signum()]
            } else {
                na::vector![(dy / 1.5).abs() * dx.signum(), dy]
            }),
            Ratio::Golden => out.push(if dx.abs() > dy.abs() {
                na::vector![dx, (dx / 1.618).abs() * dy.signum()]
            } else {
                na::vector![(dy / 1.618).abs() * dx.signum(), dy]
            }),
            Ratio::Combined => {
                for rr in [Ratio::Horizontal, Ratio::Vertical, Ratio::OneToOne, Ratio::ThreeToTwo, Ratio::Golden] {
                    let v = na::vector![dx, dy];
                    let _ = v;
                    match rr {
                        Ratio::Horizontal => out.push(na::vector![dx, 0.0]),
                        Ratio::Vertical => out.push(na::vector![0.0, dy]),
                        Ratio::OneToOne => out.push(if dx.abs() > dy.abs() {
                            na::vector![dx, dx.abs() * dy.signum()]
                        } else {
                            na::vector![dy.abs() * dx.signum(), dy]
                        }),
                        Ratio::ThreeToTwo => out.push(if dx.abs() > dy.abs() {
                            na::vector![dx, (dx / 1.5).abs() * dy.signum()]
                        } else {
                            na::vector![(dy / 1.5).abs() * dx.signum(), dy]
                        }),
                        _ => out.push(if dx.abs() > dy.abs() {
                            na::vector![dx, (dx / 1.618).abs() * dy.signum()]
                        } else {
                            na::vector![(dy / 1.618).abs() * dx.signum(), dy]
                        }),
                    }
                }
            }
        }
    };
    push_ratio(r, &mut out);
    if always_hv && r != Ratio::None {
        out.push(na::vector![dx, 0.0]);
        out.push(na::vector![0.0, dy]);
    }
    out
}

fn up_style() -> UpStyle {
    UpStyle::Smooth(UpSmooth::default())
}
fn ink_style() -> InkStyle {
    InkStyle::Smooth(InkSmooth::default())
}
#[derive(Clone, Copy, Debug, PartialEq)]
enum Which {
    Line, Arrow, Rect, Grid, Cs2, Cs3, QuadCs, Ellipse, FociEllipse, QuadBez, CubBez, Polyline, Polygon,
}

impl Which {
    /// Builders that insert Horizontal and Vertical themselves.
    fn always_hv(self) -> bool {
        matches!(self, Which::Line | Which::Arrow | Which::QuadBez | Which::CubBez | Which::Polyline | Which::Polygon | Which::FociEllipse)
    }
    fn name(self) -> &'static str {
        match self {
            Which::Line => "line", Which::Arrow => "arrow", Which::Rect => "rect",
            Which::Grid => "grid", Which::Cs2 => "coordsystem2d", Which::Cs3 => "coordsystem3d",
            Which::QuadCs => "quadrantcoordsystem2d", Which::Ellipse => "ellipse",
            Which::FociEllipse => "fociellipse", Which::QuadBez => "quadbez", Which::CubBez => "cubbez",
            Which::Polyline => "polyline", Which::Polygon => "polygon",
        }
    }
}

const WHICH: [Which; 13] = [
    Which::Line, Which::Arrow, Which::Rect, Which::Grid, Which::Cs2, Which::Cs3, Which::QuadCs,
    Which::Ellipse, Which::FociEllipse, Which::QuadBez, Which::CubBez, Which::Polyline, Which::Polygon,
];

struct UpDyn(Box<dyn UpBuildable<Emit = UpShape>>);
struct InkDyn(Box<dyn InkBuildable<Emit = InkShape>>);

fn up_builder(which: Which, x: f64, y: f64) -> UpDyn {
    let el = UpElement::new(na::vector![x, y], 0.5);
    let now = std::time::Instant::now();
    let b: Box<dyn UpBuildable<Emit = UpShape>> = match which {
        Which::Line => Box::new(UpLine::start(el, now)),
        Which::Arrow => Box::new(UpArrow::start(el, now)),
        Which::Rect => Box::new(UpRect::start(el, now)),
        Which::Grid => Box::new(UpGrid::start(el, now)),
        Which::Cs2 => Box::new(UpCs2::start(el, now)),
        Which::Cs3 => Box::new(UpCs3::start(el, now)),
        Which::QuadCs => Box::new(UpQuadCs::start(el, now)),
        Which::Ellipse => Box::new(UpEllipse::start(el, now)),
        Which::FociEllipse => Box::new(UpFoci::start(el, now)),
        Which::QuadBez => Box::new(UpQuadBez::start(el, now)),
        Which::CubBez => Box::new(UpCubBez::start(el, now)),
        Which::Polyline => Box::new(UpPolyline::start(el, now)),
        Which::Polygon => Box::new(UpPoly::start(el, now)),
    };
    UpDyn(b)
}

fn ink_builder(which: Which, x: f64, y: f64) -> InkDyn {
    let el = InkElement::new(na::vector![x, y], 0.5);
    let now = InkInstant::from_millis_f64(0.0);
    let b: Box<dyn InkBuildable<Emit = InkShape>> = match which {
        Which::Line => Box::new(InkLine::start(el, now)),
        Which::Arrow => Box::new(InkArrow::start(el, now)),
        Which::Rect => Box::new(InkRect::start(el, now)),
        Which::Grid => Box::new(InkGrid::start(el, now)),
        Which::Cs2 => Box::new(InkCs2::start(el, now)),
        Which::Cs3 => Box::new(InkCs3::start(el, now)),
        Which::QuadCs => Box::new(InkQuadCs::start(el, now)),
        Which::Ellipse => Box::new(InkEllipse::start(el, now)),
        Which::FociEllipse => Box::new(InkFoci::start(el, now)),
        Which::QuadBez => Box::new(InkQuadBez::start(el, now)),
        Which::CubBez => Box::new(InkCubBez::start(el, now)),
        Which::Polyline => Box::new(InkPolyline::start(el, now)),
        Which::Polygon => Box::new(InkPoly::start(el, now)),
    };
    InkDyn(b)
}

fn same_progress(what: &str, up: &UpProgress<UpShape>, ink: &InkProgress<InkShape>) {
    let a = format!(
        "{:?}",
        match up {
            UpProgress::InProgress => "InProgress".to_string(),
            UpProgress::EmitContinue(v) => format!("EmitContinue({})", serde_json::to_string(v).unwrap()),
            UpProgress::Finished(v) => format!("Finished({})", serde_json::to_string(v).unwrap()),
        }
    );
    let b = format!(
        "{:?}",
        match ink {
            InkProgress::InProgress => "InProgress".to_string(),
            InkProgress::EmitContinue(v) => format!("EmitContinue({})", serde_json::to_string(v).unwrap()),
            InkProgress::Finished(v) => format!("Finished({})", serde_json::to_string(v).unwrap()),
        }
    );
    same(what, &a, &b);
}

/// One step: both builders get the event, then the progress, bounds and the drawn preview
/// are compared.
fn step(
    which: Which,
    ratio: Ratio,
    ctx: &str,
    up: &mut UpDyn,
    ink: &mut InkDyn,
    input: &Input,
) -> bool {
    let uc = up_constraints(ratio);
    let ic = ink_constraints(ratio);
    let u = up.0.handle_event(input.up(), std::time::Instant::now(), uc);
    let k = ink.0.handle_event(input.ink(), InkInstant::from_millis_f64(0.0), ic);
    let _ = which;
    same_progress(&format!("{ctx} progress"), &u.progress, &k.progress);
    same(&format!("{ctx} handled"), &u.handled, &k.handled);
    same(&format!("{ctx} propagate"), &format!("{:?}", u.propagate), &format!("{:?}", k.propagate));

    // The previews. Shape builders draw with the smooth style everywhere; textured shapes
    // other than lines are `unimplemented!()` upstream and are not exercised here (the
    // textured shape parity lives in the drawing group). Rough pen paths are also
    // unimplemented; these builders emit shapes, not pen paths.
    let up_px = {
        let surface = cairo::new_surface(cairo::W, cairo::H);
        let cr = cairo::new_context(&surface);
        let mut cx = cairo::render(&cr);
        up.0.draw_styled(&mut cx, &up_style(), 1.0);
        cx.finish().unwrap();
        cairo::pixels(&surface, cairo::W, cairo::H)
    };
    let ink_px = {
        let mut scene = Scene::new();
        ink.0.draw_styled(&mut scene, &ink_style(), 1.0);
        let surface = cairo::new_surface(cairo::W, cairo::H);
        let cr = cairo::new_context(&surface);
        cairo::replay(&scene, &cr);
        cairo::pixels(&surface, cairo::W, cairo::H)
    };
    cairo::same_pixels(&format!("{ctx} preview draw"), &up_px, &ink_px, cairo::W);

    match (up.0.bounds(&up_style(), 1.0), ink.0.bounds(&ink_style(), 1.0)) {
        (Some(a), Some(b)) => same(&format!("{ctx} bounds"), &format!("{a:?}"), &format!("{b:?}")),
        (None, None) => {}
        other => panic!("{ctx} bounds option differs: {other:?}"),
    }

    let finished = matches!(u.progress, UpProgress::Finished(_));
    finished
}

/// Build a scripted event list for one builder that reaches `Finished` (when the builder
/// allows it) or just runs its steps.
fn script(rng: &mut Rng, which: Which, ratio: Ratio, wanted_len: usize) -> Vec<Input> {
    let x0 = rng.f64(-60.0, 60.0);
    let y0 = rng.f64(-60.0, 60.0);
    let hv = which.always_hv();
    // Pick points until none forms a constraint tie for this ratio setting.
    let mut pts = Vec::new();
    pts.push((x0, y0));
    let mut guard = 0;
    while pts.len() < wanted_len + 1 {
        guard += 1;
        if guard > 2000 {
            break;
        }
        let (px, py) = pts[pts.len() - 1];
        let x = (px + rng.f64(-70.0, 70.0)).clamp(-100.0, 100.0);
        let y = (py + rng.f64(-70.0, 70.0)).clamp(-100.0, 100.0);
        let (dx, dy) = (x - x0, y - y0);
        // The tie check depends on the point the builder constrains against, which differs
        // per builder and per state; the conservative check against the start is used for
        // all, which is sufficient to keep ties out of the start-anchored steps.
        if ratio != Ratio::None && ties(ratio, dx, dy, hv) {
            continue;
        }
        // A tie against the previous point too, because polyline/polygon/bezier builders
        // constrain relative to the last accepted position.
        let (dx2, dy2) = (x - px, y - py);
        if ratio != Ratio::None && ties(ratio, dx2, dy2, hv) {
            continue;
        }
        pts.push((x, y));
    }

    // Down moves are the gesture; for multi-stage builders each "click" is Down...Up.
    let mut out = Vec::new();
    out.push(Input::Down(pts[0].0, pts[0].1));
    match which {
        // These finish on the first Up after some Down moves.
        Which::Line | Which::Arrow | Which::Rect | Which::Cs2 | Which::Cs3 | Which::QuadCs | Which::Ellipse => {
            for &(x, y) in &pts[1..] {
                out.push(Input::Down(x, y));
            }
            let (x, y) = *pts.last().unwrap();
            out.push(Input::Up(x, y));
        }
        // Click-based builders. QuadBez is two clicks (cp, then end); CubBez is three
        // (cp1, cp2, end) and its Up finishes only after the end point is set; FociEllipse
        // is three clicks too (first foci, second foci, point).
        Which::QuadBez => {
            let first_n = pts.len() / 2;
            for &(x, y) in &pts[1..first_n] {
                out.push(Input::Down(x, y));
            }
            out.push(Input::Up(pts[first_n - 1].0, pts[first_n - 1].1));
            for &(x, y) in &pts[first_n..] {
                out.push(Input::Down(x, y));
            }
            let (x, y) = *pts.last().unwrap();
            out.push(Input::Up(x, y));
        }
        Which::CubBez | Which::FociEllipse => {
            let n = pts.len();
            let a = n / 3;
            let b = (2 * n) / 3;
            for &(x, y) in &pts[1..a] {
                out.push(Input::Down(x, y));
            }
            out.push(Input::Up(pts[a - 1].0, pts[a - 1].1));
            for &(x, y) in &pts[a..b] {
                out.push(Input::Down(x, y));
            }
            out.push(Input::Up(pts[b - 1].0, pts[b - 1].1));
            for &(x, y) in &pts[b..] {
                out.push(Input::Down(x, y));
            }
            let (x, y) = *pts.last().unwrap();
            out.push(Input::Up(x, y));
        }
        // Polyline/Polygon finish when a Down starts near the last completed point after an
        // Up, or on Escape.
        Which::Polyline | Which::Polygon => {
            for &(x, y) in &pts[1..] {
                out.push(Input::Down(x, y));
                out.push(Input::Up(x, y));
            }
            // Finish by returning near where we started (after the Up the builder is in Up
            // state) or by Escape. Both paths exist; pick Escape to be independent of the
            // near-start threshold.
            out.push(Input::Escape);
        }
        // Grid: first cell Down...Up, then Down on the grid and Up.
        Which::Grid => {
            let (x, y) = (x0 + rng.f64(8.0, 30.0), y0 + rng.f64(8.0, 30.0));
            if ratio != Ratio::None && ties(ratio, x - x0, y - y0, false) {
                return script(rng, which, ratio, wanted_len);
            }
            out.push(Input::Down(x, y));
            out.push(Input::Up(x, y));
            // Then pick the grid extent: a Down to transition to Grids, a move, then Up.
            let (gx, gy) = (x0 + 3.0 * (x - x0), y0 + 3.0 * (y - y0));
            out.push(Input::Down(gx, gy));
            let (mx, my) = (gx + rng.f64(-10.0, 10.0), gy + rng.f64(-10.0, 10.0));
            out.push(Input::Down(mx, my));
            out.push(Input::Up(mx, my));
        }
    }
    out
}

fn run_case(which: Which, ratio: Ratio, name: &str, inputs: &[Input]) -> bool {
    let Input::Down(x0, y0) = inputs[0] else {
        panic!("a Down first");
    };
    let mut up = up_builder(which, x0, y0);
    let mut ink = ink_builder(which, x0, y0);
    let mut finished = false;
    for (i, input) in inputs.iter().enumerate().skip(1) {
        let ctx = format!("{} '{name}' ratio {ratio:?} step {i}", which.name());
        finished = step(which, ratio, &ctx, &mut up, &mut ink, input);
        if finished {
            break;
        }
    }
    finished
}

#[test]
fn all_shape_builders_match() {
    let mut rng = Rng::new(0x5a67_e5);
    let mut cases = 0usize;
    let mut finished = 0usize;
    for &which in &WHICH {
        for &ratio in &RATIOS {
            // Hand-written deterministic first for each pair.
            let mut inputs = script(&mut rng, which, ratio, 6);
            if run_case(which, ratio, "det", &inputs) {
                finished += 1;
            }
            cases += 1;
            // Then three generated variants.
            for v in 0..3 {
                inputs = script(&mut rng, which, ratio, 3 + (v * 3) % 7);
                if run_case(which, ratio, &format!("gen{v}"), &inputs) {
                    finished += 1;
                }
                cases += 1;
            }
        }
    }
    eprintln!(
        "shape builders: {cases} scripted runs over {} builders x {} ratio settings; {finished} reached Finished",
        WHICH.len(),
        RATIOS.len()
    );
    // Every builder must be able to complete under every constraint setting: a script that
    // never reaches Finished would silently compare only partial states.
    assert_eq!(
        finished, cases,
        "a scripted shape-builder run did not reach Finished"
    );
}

#[test]
fn early_up_and_cancel_are_compared() {
    // Truncated scripts: stop the event list at every prefix (Down only, Down then Up, ...)
    // and compare what the builders do. This covers the state machines' partial states.
    let mut rng = Rng::new(0xbeef_1234);
    let mut prefixes = 0usize;
    for &which in &WHICH {
        for &ratio in &[Ratio::None, Ratio::Combined] {
            let inputs = script(&mut rng, which, ratio, 5);
            for cut in 1..inputs.len() {
                let Input::Down(x0, y0) = inputs[0] else { panic!() };
                let mut up = up_builder(which, x0, y0);
                let mut ink = ink_builder(which, x0, y0);
                for (i, input) in inputs[1..cut].iter().enumerate() {
                    let ctx = format!("prefix {} '{:?}' cut {cut} step {}", which.name(), ratio, i + 1);
                    if step(which, ratio, &ctx, &mut up, &mut ink, input) {
                        break;
                    }
                }
                prefixes += 1;
            }
        }
    }
    // A script that ends with Cancel, and one with a Proximity in the middle, so every
    // input kind is exercised on every builder.
    for &which in &WHICH {
        let Input::Down(x0, y0) = Input::Down(10.0, 10.0) else { unreachable!() };
        let mut up = up_builder(which, x0, y0);
        let mut ink = ink_builder(which, x0, y0);
        let mut finished = step(which, Ratio::None, &format!("cancel {} proximity", which.name()), &mut up, &mut ink, &Input::Proximity(30.0, 25.0));
        assert!(!finished);
        finished = step(which, Ratio::None, &format!("cancel {} down", which.name()), &mut up, &mut ink, &Input::Down(40.0, 30.0));
        let _ = finished;
        step(which, Ratio::None, &format!("cancel {} up", which.name()), &mut up, &mut ink, &Input::Up(40.0, 30.0));
        let mut up = up_builder(which, x0, y0);
        let mut ink = ink_builder(which, x0, y0);
        step(which, Ratio::None, &format!("cancel {} down", which.name()), &mut up, &mut ink, &Input::Down(40.0, 30.0));
        step(which, Ratio::None, &format!("cancel {}", which.name()), &mut up, &mut ink, &Input::Cancel);
    }
    eprintln!("shape builder prefixes: {prefixes} truncated runs");
}

#[test]
fn cancel_finishes_without_a_shape() {
    for &which in &WHICH {
        let mut up = up_builder(which, 10.0, 10.0);
        let mut ink = ink_builder(which, 10.0, 10.0);
        let c = InkConstraints::default();
        let uc = UpConstraints::default();
        up.0.handle_event(UpPenEvent::Down { element: UpElement::new(na::vector![40.0, 30.0], 0.5), modifier_keys: HashSet::new() }, std::time::Instant::now(), uc.clone());
        ink.0.handle_event(InkPenEvent::Down { element: InkElement::new(na::vector![40.0, 30.0], 0.5), modifier_keys: HashSet::new() }, InkInstant::from_millis_f64(0.0), c.clone());
        let u = up.0.handle_event(UpPenEvent::Cancel, std::time::Instant::now(), uc);
        let k = ink.0.handle_event(InkPenEvent::Cancel, InkInstant::from_millis_f64(0.0), c);
        same_progress(&format!("{} cancel", which.name()), &u.progress, &k.progress);
        let _ = format!("{:?} {:?}", u, k);
    }
}

#[test]
fn constraint_ties_exist_and_are_platform_defined() {
    // Document the boundary the other tests avoid: with several ratios enabled upstream
    // iterates a HashSet, so an exact tie between two ratio constraints is resolved by hash
    // order. This test only proves such inputs exist (the port keeps the HashSet too); it
    // does not assert which ratio wins, because upstream does not define it.
    let v = na::vector![10.0_f64, 10.0_f64];
    let one_to_one_is_tie = v;
    // For (10,10): OneToOne gives (10,10) (distance 0), others are farther; no tie.
    // A tie: find dx, dy where Horizontal and OneToOne are equally distant:
    //   Horizontal -> (dx, 0), distance |dy|;
    //   OneToOne with |dx|>|dy| -> (dx, dx*sign(dy)) -> distance |dx| - |dy| ... solve |dy| = | |dx| - |dy| |.
    // With dy>0, dx>dy: distance = dx - dy. Tie when dy == dx - dy -> dx = 2dy.
    let dx = 10.0_f64;
    let dy = 5.0_f64;
    let h = na::vector![dx, 0.0];
    let o = na::vector![dx, dx.abs() * dy.signum()];
    let d_h = (h - na::vector![dx, dy]).norm();
    let d_o = (o - na::vector![dx, dy]).norm();
    assert!((d_h - d_o).abs() < 1e-12, "constructed tie: {d_h} vs {d_o}");
    let _ = one_to_one_is_tie;
    // Both crates fail identically on the tie (same code), so the parity tests do not use
    // it; this assertion records why.
    let ratios: HashSet<UpRatio> = [UpRatio::Horizontal, UpRatio::OneToOne].into_iter().collect();
    let c = UpConstraints { enabled: true, ratios };
    let out = c.constrain(na::vector![dx, dy]);
    assert!(out == h || out == o, "tie resolved to one of the two candidates");
}
