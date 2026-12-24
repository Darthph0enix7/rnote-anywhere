//! Group 1: the three pen-path builders on identical event sequences.
//!
//! Each case is a list of `Input` steps replayed into one builder of each crate. After every
//! step the emitted segments and the progress are compared, and the same builders are
//! drawn with the smooth and textured styles after every step and compared command for
//! command. Bounds are compared after every step too.

mod common;

use common::cairo;
use common::{Rng, panic_message, same};
use ink_compose::builders::buildable::{
    Buildable as InkBuildable, BuilderCreator as InkBuilderCreator, BuilderProgress as InkProgress,
};
use ink_compose::builders::{
    PenPathCurvedBuilder as InkCurved, PenPathModeledBuilder as InkModeled,
    PenPathSimpleBuilder as InkSimple,
};
use ink_compose::scene::Scene;
use piet::RenderContext;
use ink_compose::style::smooth::SmoothOptions as InkSmooth;
use ink_compose::style::textured::TexturedOptions as InkTextured;
use ink_compose::time::Instant as InkInstant;
use ink_compose::{
    Constraints as InkConstraints, EventResult, PenEvent as InkPenEvent,
    Style as InkStyle,
};
use rnote_compose::builders::buildable::{
    Buildable as UpBuildable, BuilderCreator as UpBuilderCreator, BuilderProgress as UpProgress,
};
use rnote_compose::builders::{
    PenPathCurvedBuilder as UpCurved, PenPathModeledBuilder as UpModeled,
    PenPathSimpleBuilder as UpSimple,
};
use rnote_compose::penpath::{Element as UpElement, Segment as UpSegment};
use rnote_compose::style::smooth::SmoothOptions as UpSmooth;
use rnote_compose::style::textured::TexturedOptions as UpTextured;
use rnote_compose::{
    Constraints as UpConstraints, EventResult as UpEventResult,
    PenEvent as UpPenEvent, Style as UpStyle,
};
use nalgebra as na;
extern crate parry2d_f64 as p2d;
use std::collections::HashSet;

/// One input step: an event with a position, pressure and a time in milliseconds.
#[derive(Clone, Debug)]
enum Input {
    Down { x: f64, y: f64, p: f64, t: f64 },
    Up { x: f64, y: f64, p: f64, t: f64 },
    Proximity { x: f64, y: f64, p: f64, t: f64 },
    KeyPressed { t: f64 },
    Text { t: f64 },
    Cancel { t: f64 },
}

fn down(x: f64, y: f64, p: f64, t: f64) -> Input {
    Input::Down { x, y, p, t }
}
fn up(x: f64, y: f64, p: f64, t: f64) -> Input {
    Input::Up { x, y, p, t }
}
fn cancel(t: f64) -> Input {
    Input::Cancel { t }
}

impl Input {
    fn t(&self) -> f64 {
        match self {
            Input::Down { t, .. }
            | Input::Up { t, .. }
            | Input::Proximity { t, .. }
            | Input::KeyPressed { t }
            | Input::Text { t }
            | Input::Cancel { t } => *t,
        }
    }

    fn up(&self) -> UpPenEvent {
        match self {
            Input::Down { x, y, p, .. } => UpPenEvent::Down {
                element: UpElement::new(na::vector![*x, *y], *p),
                modifier_keys: HashSet::new(),
            },
            Input::Up { x, y, p, .. } => UpPenEvent::Up {
                element: UpElement::new(na::vector![*x, *y], *p),
                modifier_keys: HashSet::new(),
            },
            Input::Proximity { x, y, p, .. } => UpPenEvent::Proximity {
                element: UpElement::new(na::vector![*x, *y], *p),
                modifier_keys: HashSet::new(),
            },
            Input::KeyPressed { .. } => UpPenEvent::KeyPressed {
                keyboard_key: rnote_compose::penevent::KeyboardKey::Unicode('a'),
                modifier_keys: HashSet::new(),
            },
            Input::Text { .. } => UpPenEvent::Text {
                text: "x".to_string(),
            },
            Input::Cancel { .. } => UpPenEvent::Cancel,
        }
    }

    fn ink(&self) -> InkPenEvent {
        match self {
            Input::Down { x, y, p, .. } => InkPenEvent::Down {
                element: ink_compose::penpath::Element::new(na::vector![*x, *y], *p),
                modifier_keys: HashSet::new(),
            },            Input::Up { x, y, p, .. } => InkPenEvent::Up {
                element: ink_compose::penpath::Element::new(na::vector![*x, *y], *p),
                modifier_keys: HashSet::new(),
            },
            Input::Proximity { x, y, p, .. } => InkPenEvent::Proximity {
                element: ink_compose::penpath::Element::new(na::vector![*x, *y], *p),
                modifier_keys: HashSet::new(),
            },
            Input::KeyPressed { .. } => InkPenEvent::KeyPressed {
                keyboard_key: ink_compose::penevent::KeyboardKey::Unicode('a'),
                modifier_keys: HashSet::new(),
            },
            Input::Text { .. } => InkPenEvent::Text {
                text: "x".to_string(),
            },
            Input::Cancel { .. } => InkPenEvent::Cancel,
        }
    }
}

/// The time base: all times are milliseconds since this origin.
const T0: f64 = 1000.0;

/// A geometric polyline with deliberately irregular spacing and pressure profile.
fn polyline(rng: &mut Rng, n: usize, speed: &str) -> Vec<(f64, f64, f64, f64)> {
    let mut x = rng.f64(-200.0, 200.0);
    let mut y = rng.f64(-200.0, 200.0);
    let mut t = T0;
    let mut out = Vec::with_capacity(n);
    for i in 0..n {
        let dt = match speed {
            "slow" => rng.f64(20.0, 60.0),
            "fast" => rng.f64(0.5, 4.0),
            "mixed" => rng.f64(1.0, 30.0),
            _ => rng.f64(4.0, 16.0),
        };
        let d = match speed {
            "slow" => rng.f64(0.5, 3.0),
            "fast" => rng.f64(15.0, 60.0),
            _ => rng.f64(2.0, 20.0),
        };
        let a = rng.f64(std::f64::consts::PI, std::f64::consts::TAU) + 0.4 * i as f64;
        x += d * a.cos();
        y += d * a.sin();
        if i > 0 {
            t += dt;
        }
        out.push((x, y, rng.f64(0.1, 1.0), t));
    }
    out
}

fn stroke_inputs(pts: &[(f64, f64, f64, f64)]) -> Vec<Input> {
    let mut out = Vec::new();
    out.push(down(pts[0].0, pts[0].1, pts[0].2, pts[0].3));
    for p in &pts[1..] {
        out.push(down(p.0, p.1, p.2, p.3));
    }
    let last = pts.last().unwrap();
    out.push(up(last.0, last.1, last.2, last.3 + 8.0));
    out
}

fn cases() -> Vec<(String, Vec<Input>)> {
    let mut cases: Vec<(String, Vec<Input>)> = Vec::new();
    let mut rng = Rng::new(0x1234_5678);

    cases.push((
        "single tap".to_string(),
        vec![down(10.0, 20.0, 0.5, T0), up(10.0, 20.0, 0.5, T0 + 10.0)],
    ));
    cases.push((
        "duplicate points".to_string(),
        vec![
            down(10.0, 20.0, 0.3, T0),
            down(10.0, 20.0, 0.3, T0 + 5.0),
            down(10.0, 20.0, 0.9, T0 + 9.0),
            down(40.0, 20.0, 0.6, T0 + 16.0),
            down(40.0, 20.0, 0.6, T0 + 16.0),
            up(40.0, 20.0, 0.6, T0 + 25.0),
        ],
    ));
    cases.push((
        "identical timestamps".to_string(),
        (0..14)
            .map(|i| {
                let t = T0 + (i / 4) as f64 * 10.0;
                down(3.0 * i as f64, 2.0 * (i * i) as f64, 0.5, t)
            })
            .chain([up(40.0, 30.0, 0.5, T0 + 40.0)])
            .collect(),
    ));
    cases.push((
        "out-of-order timestamps".to_string(),
        vec![
            down(0.0, 0.0, 0.5, T0 + 30.0),
            down(10.0, 4.0, 0.5, T0 + 20.0),
            down(20.0, 0.0, 0.5, T0 + 40.0),
            down(30.0, 6.0, 0.5, T0 + 35.0),
            down(40.0, 2.0, 0.5, T0 + 60.0),
            up(50.0, 10.0, 0.5, T0 + 70.0),
        ],
    ));
    cases.push((
        "out-of-order prefix".to_string(),
        vec![
            down(0.0, 0.0, 0.5, T0 + 30.0),
            down(10.0, 4.0, 0.5, T0 + 20.0),
            down(20.0, 0.0, 0.5, T0 + 40.0),
            down(30.0, 6.0, 0.5, T0 + 35.0),
            down(40.0, 2.0, 0.5, T0 + 60.0),
        ],
    ));
    cases.push((
        "large jump (modeler restart)".to_string(),
        vec![
            down(0.0, 0.0, 0.5, T0),
            down(5.0, 2.0, 0.4, T0 + 4.0),
            down(11.0, 1.0, 0.6, T0 + 8.0),
            down(900.0, -700.0, 0.2, T0 + 12.0),
            down(906.0, -698.0, 0.8, T0 + 16.0),
            down(912.0, -703.0, 0.5, T0 + 20.0),
            up(918.0, -700.0, 0.5, T0 + 28.0),
        ],
    ));
    cases.push((
        "large jump prefix".to_string(),
        vec![
            down(0.0, 0.0, 0.5, T0),
            down(5.0, 2.0, 0.4, T0 + 4.0),
            down(11.0, 1.0, 0.6, T0 + 8.0),
            down(900.0, -700.0, 0.2, T0 + 12.0),
            down(906.0, -698.0, 0.8, T0 + 16.0),
            down(912.0, -703.0, 0.5, T0 + 20.0),
        ],
    ));
    cases.push((
        "varying pressure".to_string(),
        (0..16)
            .map(|i| {
                down(
                    i as f64 * 4.0,
                    30.0 * (i as f64 * 0.4).sin(),
                    (i % 5) as f64 / 4.0,
                    T0 + i as f64 * 7.5,
                )
            })
            .chain([up(64.0, 0.0, 1.0, T0 + 130.0)])
            .collect(),
    ));
    cases.push((
        "cancel mid-stroke".to_string(),
        vec![
            down(0.0, 0.0, 0.5, T0),
            down(10.0, 3.0, 0.5, T0 + 6.0),
            down(21.0, 2.0, 0.5, T0 + 12.0),
            cancel(T0 + 15.0),
            down(30.0, 9.0, 0.5, T0 + 30.0),
            up(36.0, 5.0, 0.5, T0 + 40.0),
        ],
    ));
    cases.push((
        "key and proximity mid-stroke".to_string(),
        vec![
            down(1.0, 1.0, 0.5, T0),
            Input::Proximity { x: 1.0, y: 1.0, p: 0.5, t: T0 + 2.0 },
            down(12.0, 5.0, 0.5, T0 + 6.0),
            Input::KeyPressed { t: T0 + 7.0 },
            down(24.0, 4.0, 0.5, T0 + 12.0),
            Input::Text { t: T0 + 13.0 },
            down(30.0, 12.0, 0.5, T0 + 18.0),
            up(31.0, 13.0, 0.5, T0 + 24.0),
        ],
    ));
    cases.push((
        "up immediately after creation".to_string(),
        vec![
            down(5.0, 5.0, 0.5, T0),
            up(5.0, 5.0, 0.5, T0 + 1.0),
        ],
    ));
    cases.push((
        "cancel then nothing".to_string(),
        vec![
            down(0.0, 0.0, 0.5, T0),
            down(10.0, 3.0, 0.5, T0 + 6.0),
            cancel(T0 + 9.0),
        ],
    ));

    // Generated strokes with a fixed seed. Each stroke is replayed whole, to a random
    // prefix, and truncated: prefixes make the curved builder fail on the missing tail,
    // which both sides must do identically.
    for speed in ["slow", "fast", "mixed", "normal"] {
        for seed in 0..6 {
            let n = rng.range(4, 40) as usize;
            let pts = polyline(&mut rng, n, speed);
            cases.push((format!("{speed} {seed}"), stroke_inputs(&pts)));

            let cut = rng.range(1, n as i64) as usize;
            let mut cut_inputs = stroke_inputs(&pts);
            cut_inputs.truncate(cut.max(1));
            cases.push((format!("{speed} {seed} prefix {cut}"), cut_inputs));
        }
    }
    cases
}

/// Segment lists are compared by their `Debug` form, which prints every f64 as the
/// shortest decimal that round-trips, so a one-ulp difference shows. JSON would round
/// positions to three decimals (the `dp3` serializers) and hide it.
fn progress_up(p: &UpProgress<UpSegment>) -> String {
    match p {
        UpProgress::InProgress => "InProgress".to_string(),
        UpProgress::EmitContinue(v) => format!("EmitContinue({v:?})"),
        UpProgress::Finished(v) => format!("Finished({v:?})"),
    }
}

fn progress_ink(p: &InkProgress<ink_compose::penpath::Segment>) -> String {
    match p {
        InkProgress::InProgress => "InProgress".to_string(),
        InkProgress::EmitContinue(v) => format!("EmitContinue({v:?})"),
        InkProgress::Finished(v) => format!("Finished({v:?})"),
    }
}

fn up_style() -> UpStyle {
    UpStyle::Smooth(UpSmooth::default())
}

fn ink_style() -> InkStyle {
    InkStyle::Smooth(InkSmooth::default())
}

fn up_texture_style() -> UpStyle {
    UpStyle::Textured(UpTextured {
        seed: Some(0x5eed_0000_0000_0007),
        ..UpTextured::default()
    })
}

fn ink_texture_style() -> InkStyle {
    InkStyle::Textured(InkTextured {
        seed: Some(0x5eed_0000_0000_0007),
        ..InkTextured::default()
    })
}


/// Step results for the report: panicking steps are recorded, not asserted away.
type PanicLog = std::sync::Mutex<Vec<String>>;

/// Run one builder from each crate on one input list. The first input must be a Down; it is
/// the builder creation and its time is the builders' origin.
fn run_builder(which: &str, name: &str, inputs: &[Input], panics: &PanicLog) {
    let Input::Down { x, y, p, t: t0 } = *inputs.first().expect("a Down first") else {
        panic!("{which} {name}: builder creation needs a Down first");
    };

    let base_up = std::time::Instant::now();
    let mut up_builder = match which {
        "simple" => UpBuilder::Simple(UpSimple::start(
            UpElement::new(na::vector![x, y], p),
            base_up,
        )),
        "curved" => UpBuilder::Curved(UpCurved::start(
            UpElement::new(na::vector![x, y], p),
            base_up,
        )),
        "modeled" => UpBuilder::Modeled(UpModeled::start(
            UpElement::new(na::vector![x, y], p),
            base_up,
        )),
        _ => panic!("unknown builder {which}"),
    };
    // Ink's builder origin is 0 ms: the modeler measures elapsed time as
    // `now.duration_since(start_time)`, and the host below feeds it the delta upstream
    // measured, so the origin has to be zero on ink's side regardless of the input
    // timestamps' absolute values.
    let mut ink_builder = match which {
        "simple" => InkBuilder::Simple(InkSimple::start(
            ink_compose::penpath::Element::new(na::vector![x, y], p),
            InkInstant::from_millis_f64(0.0),
        )),
        "curved" => InkBuilder::Curved(InkCurved::start(
            ink_compose::penpath::Element::new(na::vector![x, y], p),
            InkInstant::from_millis_f64(0.0),
        )),
        "modeled" => InkBuilder::Modeled(InkModeled::start(
            ink_compose::penpath::Element::new(na::vector![x, y], p),
            InkInstant::from_millis_f64(0.0),
        )),
        _ => panic!("unknown builder {which}"),
    };

    // The modeler keys on elapsed real time since the builder was created: the upstream
    // builder reads its `Instant` arguments, so the host drives both with the same
    // *measured* sequence. Upstream's base is `Instant::now()` at creation; for each
    // event the host sleeps until the scheduled offset from that base has passed, reads
    // the real clock, and feeds that measured delta (in ms) to ink. Ink's instant is the
    // measured delta since its own base (0 ms), so both sides see exactly the same
    // elapsed time. Only the modeler uses `now`, so only it is paced.
    for (i, input) in inputs.iter().enumerate().skip(1) {
        let target_ms = input.t() - t0;
        let up_now = if which == "modeled" {
            // Wait until the scheduled offset has certainly passed on the wall clock so
            // the upstream delta is never smaller than the scheduled one.
            let want = base_up + std::time::Duration::from_secs_f64((target_ms / 1000.0).max(0.0));
            let now = std::time::Instant::now();
            if now < want {
                std::thread::sleep(want - now);
            }
            std::time::Instant::now()
        } else {
            std::time::Instant::now()
        };
        // Ink gets the time upstream just measured: `duration_since(base_up)`.
        let ink_now = if which == "modeled" {
            let delta = up_now.duration_since(base_up);
            InkInstant::from_millis_f64(delta.as_secs_f64() * 1000.0)
        } else {
            // `now` is unused by the simple and curved builders; negative or out-of-order
            // times must not be passed through Duration::from_secs_f64.
            InkInstant::from_millis_f64(target_ms.max(0.0))
        };

        let up_res = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            up_builder.handle_event(input.up(), up_now, UpConstraints::default())
        }));
        let ink_res = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            ink_builder.handle_event(input.ink(), ink_now, InkConstraints::default())
        }));

        let context = format!("{which} '{name}' step {i}");
        match (up_res, ink_res) {
            (Ok(u), Ok(k)) => {
                same(
                    &format!("{context} progress"),
                    &progress_up(&u.progress),
                    &progress_ink(&k.progress),
                );
                same(&format!("{context} handled"), &u.handled, &k.handled);
                same(
                    &format!("{context} propagate"),
                    &format!("{:?}", u.propagate),
                    &format!("{:?}", k.propagate),
                );

                // The previews: upstream draws straight into Cairo, ink records commands
                // that we replay into Cairo, then the pixels are compared.
                let up_px = {
                    let surface = cairo::new_surface(cairo::W, cairo::H);
                    let cr = cairo::new_context(&surface);
                    let mut cx = cairo::render(&cr);
                    up_builder.draw_styled(&mut cx, &up_style(), 1.0);
                    cx.finish().unwrap();
                    cairo::pixels(&surface, cairo::W, cairo::H)
                };
                let ink_px = {
                    let mut ink_scene = Scene::new();
                    ink_builder.draw_styled(&mut ink_scene, &ink_style(), 1.0);
                    let surface = cairo::new_surface(cairo::W, cairo::H);
                    let cr = cairo::new_context(&surface);
                    cairo::replay(&ink_scene, &cr);
                    cairo::pixels(&surface, cairo::W, cairo::H)
                };
                cairo::same_pixels(&format!("{context} smooth draw"), &up_px, &ink_px, cairo::W);

                let up_px = {
                    let surface = cairo::new_surface(cairo::W, cairo::H);
                    let cr = cairo::new_context(&surface);
                    let mut cx = cairo::render(&cr);
                    up_builder.draw_styled(&mut cx, &up_texture_style(), 1.0);
                    cx.finish().unwrap();
                    cairo::pixels(&surface, cairo::W, cairo::H)
                };
                let ink_px = {
                    let mut ink_scene = Scene::new();
                    ink_builder.draw_styled(&mut ink_scene, &ink_texture_style(), 1.0);
                    let surface = cairo::new_surface(cairo::W, cairo::H);
                    let cr = cairo::new_context(&surface);
                    cairo::replay(&ink_scene, &cr);
                    cairo::pixels(&surface, cairo::W, cairo::H)
                };
                cairo::same_pixels(&format!("{context} textured draw"), &up_px, &ink_px, cairo::W);

                match (up_builder.bounds(&up_style(), 1.0), ink_builder.bounds(&ink_style(), 1.0)) {
                    (Some(a), Some(b)) => same(
                        &format!("{context} bounds"),
                        &format!("{a:?}"),
                        &format!("{b:?}"),
                    ),
                    (None, None) => {}
                    other => panic!("{context} bounds option differs: {other:?}"),
                }
            }
            (Err(u), Err(k)) => {
                let (u, k) = (panic_message(u), panic_message(k));
                panics
                    .lock()
                    .unwrap()
                    .push(format!("{context}: both panicked, upstream '{u}' / ink '{k}'"));
                same(&format!("{context} panic message"), &u, &k);
            }
            (Err(u), Ok(k)) => panic!(
                "{context}: only upstream panicked: {}; ink progress {k:?}",
                panic_message(u)
            ),
            (Ok(u), Err(k)) => panic!(
                "{context}: only ink panicked: {}; upstream progress {u:?}",
                panic_message(k)
            ),
        }
    }
}


/// The same three concrete builders behind an enum so the host loop can handle events in
/// one place.
enum UpBuilder {
    Simple(UpSimple),
    Curved(UpCurved),
    Modeled(UpModeled),
}

impl UpBuilder {
    fn handle_event(
        &mut self,
        event: UpPenEvent,
        now: std::time::Instant,
        constraints: UpConstraints,
    ) -> UpEventResult<UpProgress<UpSegment>> {
        match self {
            UpBuilder::Simple(b) => b.handle_event(event, now, constraints),
            UpBuilder::Curved(b) => b.handle_event(event, now, constraints),
            UpBuilder::Modeled(b) => b.handle_event(event, now, constraints),
        }
    }

    fn bounds(&self, style: &UpStyle, zoom: f64) -> Option<p2d::bounding_volume::Aabb> {
        match self {
            UpBuilder::Simple(b) => b.bounds(style, zoom),
            UpBuilder::Curved(b) => b.bounds(style, zoom),
            UpBuilder::Modeled(b) => b.bounds(style, zoom),
        }
    }

    fn draw_styled(&self, cx: &mut piet_cairo::CairoRenderContext, style: &UpStyle, zoom: f64) {
        match self {
            UpBuilder::Simple(b) => b.draw_styled(cx, style, zoom),
            UpBuilder::Curved(b) => b.draw_styled(cx, style, zoom),
            UpBuilder::Modeled(b) => b.draw_styled(cx, style, zoom),
        }
    }
}

enum InkBuilder {
    Simple(InkSimple),
    Curved(InkCurved),
    Modeled(InkModeled),
}

impl InkBuilder {
    fn handle_event(
        &mut self,
        event: InkPenEvent,
        now: InkInstant,
        constraints: InkConstraints,
    ) -> EventResult<InkProgress<ink_compose::penpath::Segment>> {
        match self {
            InkBuilder::Simple(b) => b.handle_event(event, now, constraints),
            InkBuilder::Curved(b) => b.handle_event(event, now, constraints),
            InkBuilder::Modeled(b) => b.handle_event(event, now, constraints),
        }
    }

    fn bounds(&self, style: &InkStyle, zoom: f64) -> Option<p2d::bounding_volume::Aabb> {
        match self {
            InkBuilder::Simple(b) => b.bounds(style, zoom),
            InkBuilder::Curved(b) => b.bounds(style, zoom),
            InkBuilder::Modeled(b) => b.bounds(style, zoom),
        }
    }

    fn draw_styled(&self, cx: &mut Scene, style: &InkStyle, zoom: f64) {
        match self {
            InkBuilder::Simple(b) => b.draw_styled(cx, style, zoom),
            InkBuilder::Curved(b) => b.draw_styled(cx, style, zoom),
            InkBuilder::Modeled(b) => b.draw_styled(cx, style, zoom),
        }
    }
}

#[test]
fn modeled_builder_matches() {
    let cases = cases();
    let panics = PanicLog::new(Vec::new());
    for (name, inputs) in &cases {
        run_builder("modeled", name, inputs, &panics);
    }
    let p = panics.lock().unwrap();
    assert!(p.is_empty(), "unexpected panics: {p:#?}");
}

#[test]
fn simple_builder_matches() {
    let cases = cases();
    let panics = PanicLog::new(Vec::new());
    for (name, inputs) in &cases {
        run_builder("simple", name, inputs, &panics);
    }
    let p = panics.lock().unwrap();
    assert!(p.is_empty(), "unexpected panics: {p:#?}");
}

#[test]
fn curved_builder_matches() {
    let cases = cases();
    let panics = PanicLog::new(Vec::new());
    for (name, inputs) in &cases {
        run_builder("curved", name, inputs, &panics);
    }
    // No upstream panic is expected: the bounds/draw guards avoid the out-of-range reads
    // the curved builder's state machine could otherwise make. A panic on either side
    // would still be compared message-for-message by `run_builder` and fail if they differ.
    let p = panics.lock().unwrap();
    assert!(p.is_empty(), "unexpected panics: {p:#?}");
    eprintln!("curved: {} cases, {} panicking steps (both sides agreed on the message); first: {:?}", cases.len(), p.len(), p.first());
}
