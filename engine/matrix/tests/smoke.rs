//! Smoke test: one manually driven case on both engines through public APIs.

use ink_compose::penpath::Element;
use ink_compose::time::Instant;
use ink_engine::{Engine, PenButton};
use nalgebra::vector;

#[test]
fn our_brush_stroke_through_pen_events() {
    let mut engine = Engine::default();
    let _ = engine.set_view_size(vector![800.0, 1000.0], 1.0);
    let at = |ms: f64| Instant::from_millis_f64(ms);
    let point = |x: f64, y: f64, p: f64| Element::new(vector![x, y], p);
    let accepted = engine
        .pen_down(PenButton::None, point(100.0, 100.0, 0.5), at(0.0))
        .0;
    assert!(accepted, "brush down accepted");
    for i in 1..=30 {
        let t = i as f64;
        let _ = engine.pen_move(
            point(
                100.0 + t * 8.0,
                100.0 + (t * 0.4).sin() * 30.0,
                0.5 + 0.4 * t / 30.0,
            ),
            at(t * 8.0),
        );
    }
    let _ = engine.pen_up(point(340.0, 100.0, 0.9), at(300.0));
    let snapshot = engine.take_snapshot();
    assert_eq!(snapshot.stroke_components.len(), 1);
    let stroke = snapshot.stroke_components.values().next().unwrap();
    match stroke.as_ref() {
        ink_engine::strokes::Stroke::BrushStroke(brush) => {
            // Simple builder emits one segment per move.
            assert!(
                brush.path.segments.len() >= 20,
                "{}",
                brush.path.segments.len()
            );
        }
        other => panic!("not a brush stroke: {other:?}"),
    }
    let bytes = snapshot.save_as_rnote_bytes().unwrap();
    let loaded = ink_engine::EngineSnapshot::load_from_rnote_bytes(&bytes).unwrap();
    assert_eq!(loaded.stroke_components.len(), 1);
}

#[test]
fn upstream_brush_stroke_through_pen_events() {
    use rnote_compose::penevent::{ModifierKey, PenEvent};
    use rnote_compose::penpath::Element as UpElement;
    use rnote_engine::Engine as UpEngine;
    use rnote_engine::pens::PenStyle;
    use std::collections::HashSet;
    use std::time::Instant as UpInstant;

    let mut engine = UpEngine::default();
    let _ = engine.camera_set_size(vector![800.0, 1000.0]);
    let _ = engine.change_pen_style(PenStyle::Brush);
    let point = |x: f64, y: f64, p: f64| UpElement::new(vector![x, y], p);
    let t0 = UpInstant::now();
    let mut at = |ms: u64| t0 + std::time::Duration::from_millis(ms);
    let _ = engine.handle_pen_event(
        PenEvent::Down {
            element: point(100.0, 100.0, 0.5),
            modifier_keys: HashSet::<ModifierKey>::new(),
        },
        None,
        at(0),
    );
    for i in 1..=30u64 {
        let t = i as f64;
        let _ = engine.handle_pen_event(
            PenEvent::Down {
                element: point(
                    100.0 + t * 8.0,
                    100.0 + (t * 0.4).sin() * 30.0,
                    0.5 + 0.4 * t / 30.0,
                ),
                modifier_keys: HashSet::new(),
            },
            None,
            at(i * 8),
        );
    }
    let _ = engine.handle_pen_event(
        PenEvent::Up {
            element: point(340.0, 100.0, 0.9),
            modifier_keys: HashSet::new(),
        },
        None,
        at(300),
    );
    let snapshot = engine.take_snapshot();
    assert_eq!(snapshot.stroke_components.len(), 1);
    let stroke = snapshot.stroke_components.values().next().unwrap();
    match stroke.as_ref() {
        rnote_engine::strokes::Stroke::BrushStroke(brush) => {
            assert!(
                brush.path.segments.len() >= 20,
                "{}",
                brush.path.segments.len()
            );
        }
        other => panic!("not a brush stroke: {other:?}"),
    }
}
