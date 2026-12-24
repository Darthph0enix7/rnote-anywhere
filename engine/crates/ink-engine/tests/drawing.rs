//! Drawing, erasing and undo through the public engine interface.

use ink_compose::builders::PenPathBuilderType;
use ink_compose::penpath::Element;
use ink_compose::time::Instant;
use ink_engine::pens::{BrushStyle, EraserStyle};
use ink_engine::strokes::Stroke;
use ink_engine::{Engine, EngineSnapshot, PenButton};
use nalgebra::vector;

fn at(millis: f64) -> Instant {
    Instant::from_millis_f64(millis)
}

/// A horizontal line from x 100 to 400.
fn draw(engine: &mut Engine, y: f64, start: f64) {
    let element = |i: usize| Element::new(vector![100.0 + i as f64 * 10.0, y], 0.5);
    assert!(engine.pen_down(PenButton::None, element(0), at(start)).0);
    for i in 1..30 {
        let _ = engine.pen_move(element(i), at(start + i as f64 * 8.0));
    }
    let _ = engine.pen_up(element(30), at(start + 240.0));
}

fn count(engine: &Engine) -> usize {
    engine.take_snapshot().stroke_components.len()
}

#[test]
fn every_brush_and_builder_draws_a_stroke_that_can_be_saved() {
    for builder in [
        PenPathBuilderType::Simple,
        PenPathBuilderType::Curved,
        PenPathBuilderType::Modeled,
    ] {
        for style in [BrushStyle::Marker, BrushStyle::Solid, BrushStyle::Textured] {
            let mut engine = Engine::default();
            engine.config.pens_config.brush_config.builder_type = builder;
            engine.config.pens_config.brush_config.style = style;
            draw(&mut engine, 100.0, 0.0);
            assert!(!engine.pen_is_down());
            assert_eq!(count(&engine), 1);
            let bytes = engine.take_snapshot().save_as_rnote_bytes().unwrap();
            let loaded = EngineSnapshot::load_from_rnote_bytes(&bytes).unwrap();
            assert_eq!(loaded.stroke_components.len(), 1);
        }
    }
}

#[test]
fn live_ink_is_returned_once_and_discarding_leaves_no_trace() {
    let mut engine = Engine::default();
    engine.config.pens_config.brush_config.builder_type = PenPathBuilderType::Simple;
    engine.pen_down(
        PenButton::None,
        Element::new(vector![100.0, 100.0], 0.5),
        at(0.0),
    );
    let mut inked = 0;
    for i in 1..20 {
        let x = 100.0 + i as f64 * 10.0;
        let _ = engine.pen_move(Element::new(vector![x, 100.0], 0.5), at(i as f64 * 8.0));
        inked += usize::from(!engine.take_new_ink().is_empty());
        assert!(engine.take_new_ink().is_empty());
    }
    assert!(inked > 0);
    let _ = engine.pen_discard(at(500.0));
    assert!(!engine.pen_is_down());
    assert_eq!(count(&engine), 0);
    assert!(!engine.can_undo());
}

#[test]
fn undo_and_redo_restore_strokes_and_report_what_to_redraw() {
    let mut engine = Engine::default();
    draw(&mut engine, 100.0, 0.0);
    draw(&mut engine, 300.0, 1000.0);
    engine.take_render_changes();

    let _ = engine.undo(at(2000.0));
    let changes = engine.take_render_changes();
    assert_eq!(count(&engine), 1);
    assert!(!changes.all);
    assert_eq!(changes.strokes.len(), 1);
    assert!(
        changes
            .damage
            .iter()
            .all(|b| b.mins[1] > 250.0 && b.maxs[1] < 350.0)
    );

    let _ = engine.redo(at(2001.0));
    assert_eq!(count(&engine), 2);
    assert!(!engine.can_redo());
}

#[test]
fn an_action_without_effect_after_undo_keeps_redo() {
    let mut engine = Engine::default();
    draw(&mut engine, 100.0, 0.0);
    let _ = engine.undo(at(1000.0));
    // Erase where nothing is
    let pos = Element::new(vector![700.0, 700.0], 0.5);
    engine.pen_down(PenButton::Eraser, pos, at(1100.0));
    let _ = engine.pen_up(pos, at(1110.0));
    assert!(engine.can_redo());
}

#[test]
fn a_fast_eraser_movement_leaves_no_gap_and_is_one_undo_step() {
    for style in [
        EraserStyle::TrashCollidingStrokes,
        EraserStyle::SplitCollidingStrokes,
    ] {
        let mut engine = Engine::default();
        engine.config.pens_config.eraser_config.style = style;
        draw(&mut engine, 100.0, 0.0);
        draw(&mut engine, 300.0, 1000.0);
        // Two positions only, far above and far below both strokes
        engine.pen_down(
            PenButton::Eraser,
            Element::new(vector![250.0, 20.0], 0.5),
            at(2000.0),
        );
        let _ = engine.pen_up(Element::new(vector![250.0, 500.0], 0.5), at(2008.0));
        let expected = match style {
            EraserStyle::TrashCollidingStrokes => 0,
            EraserStyle::SplitCollidingStrokes => 4,
        };
        assert_eq!(count(&engine), expected, "{style:?}");
        let _ = engine.undo(at(3000.0));
        assert_eq!(count(&engine), 2, "{style:?}");
    }
}

#[test]
fn strokes_can_not_start_far_outside_of_the_document() {
    let mut engine = Engine::default();
    let outside = engine.document.bounds().maxs.coords + vector![500.0, 0.0];
    let (accepted, _) = engine.pen_down(PenButton::None, Element::new(outside, 0.5), at(0.0));
    assert!(!accepted && !engine.pen_is_down());
}

#[test]
fn zooming_keeps_the_point_under_the_fingers() {
    let mut engine = Engine::default();
    let _ = engine.set_view_size(vector![800.0, 600.0], 2.0);
    let _ = engine.set_view_offset(vector![200.0, 200.0]);
    let finger = vector![300.0, 200.0];
    let before = (engine.camera.offset() + finger) / engine.camera.total_zoom();
    let _ = engine.zoom_around(2.5, finger);
    let after = (engine.camera.offset() + finger) / engine.camera.total_zoom();
    assert!((before - after).norm() < 1e-9);
}

#[test]
fn loading_replaces_the_document_and_clears_history() {
    let mut source = Engine::default();
    draw(&mut source, 100.0, 0.0);
    let bytes = source.take_snapshot().save_as_rnote_bytes().unwrap();

    let mut engine = Engine::default();
    draw(&mut engine, 200.0, 0.0);
    draw(&mut engine, 300.0, 1000.0);
    assert!(engine.load_rnote(b"not a file").is_err());
    assert_eq!(count(&engine), 2);
    let _ = engine.load_rnote(&bytes).unwrap();
    assert_eq!(count(&engine), 1);
    assert!(!engine.can_undo());
    assert!(engine.take_render_changes().all);
    let snapshot = engine.take_snapshot();
    let stroke = snapshot.stroke_components.values().next().unwrap();
    assert!(matches!(stroke.as_ref(), Stroke::BrushStroke(_)));
}

#[test]
fn changing_the_brush_does_not_affect_the_stroke_in_progress() {
    use ink_engine::store::chrono_comp::StrokeLayer;
    let mut engine = Engine::default();
    engine.config.pens_config.brush_config.style = BrushStyle::Marker;
    engine.pen_down(
        PenButton::None,
        Element::new(vector![100.0, 100.0], 0.5),
        at(0.0),
    );
    let mut config = engine.config.pens_config.brush_config.clone();
    config.style = BrushStyle::Solid;
    engine.set_brush_config(config);
    let _ = engine.pen_up(Element::new(vector![200.0, 100.0], 0.5), at(50.0));

    let snapshot = engine.take_snapshot();
    let key = snapshot.stroke_components.keys().next().unwrap();
    assert_eq!(engine.store.layer(key), Some(StrokeLayer::Highlighter));
    let Stroke::BrushStroke(stroke) = snapshot.stroke_components[key].as_ref() else {
        panic!("not a brush stroke");
    };
    assert_eq!(stroke.style.stroke_width(), 12.0);
}

#[test]
fn settings_out_of_range_are_corrected() {
    let mut engine = Engine::default();
    let mut brush = engine.config.pens_config.brush_config.clone();
    brush.solid_options.stroke_width = -5.0;
    brush.textured_options.density = 1e9;
    engine.set_brush_config(brush);
    assert_eq!(
        engine
            .config
            .pens_config
            .brush_config
            .solid_options
            .stroke_width,
        0.1
    );
    assert_eq!(
        engine
            .config
            .pens_config
            .brush_config
            .textured_options
            .density,
        100.0
    );

    let mut json = serde_json::to_value(engine.document.config).unwrap();
    json["format"]["width"] = 0.into();
    json["background"]["pattern_size"] = serde_json::json!([0, -3]);
    let _ = engine.set_document_config(serde_json::from_value(json).unwrap());
    assert_eq!(engine.document.config.format.width(), 1.0);
    assert_eq!(
        engine.document.config.background.pattern_size,
        vector![1.0, 1.0]
    );
}

#[test]
fn a_fixed_layout_fits_whole_pages_around_the_content() {
    use ink_engine::document::Layout;
    let mut engine = Engine::default();
    let mut config = engine.document.config;
    config.layout = Layout::FixedSize;
    let _ = engine.set_document_config(config);
    let page = config.format.size();
    assert_eq!(engine.document.bounds().extents(), page);
    // Past the page edge, but within the distance where a stroke can still start
    draw(&mut engine, page[1] + 10.0, 0.0);
    let _ = engine.set_layout(Layout::SemiInfinite);
    let _ = engine.set_document_config(config);
    let extents = engine.document.bounds().extents();
    assert_eq!(extents[0], page[0]);
    assert_eq!(extents[1], page[1] * 2.0);
}

#[test]
fn a_new_infinite_document_fills_the_view_and_does_not_jump_on_the_first_stroke() {
    let mut engine = Engine::default();
    let _ = engine.set_view_size(vector![1280.0, 800.0], 2.0);
    let (view, before) = (engine.camera.viewport(), engine.document.bounds());
    assert!(before.mins[0] <= view.mins[0] && before.maxs[0] >= view.maxs[0]);
    assert!(before.mins[1] <= view.mins[1] && before.maxs[1] >= view.maxs[1]);
    draw(&mut engine, 100.0, 0.0);
    assert_eq!(engine.document.bounds(), before);
}

#[test]
fn bristles_are_kept_in_the_file_and_when_a_stroke_is_split() {
    use ink_engine::strokes::BrushTexture;
    let textures = |snapshot: &EngineSnapshot| -> Vec<BrushTexture> {
        let strokes = snapshot.stroke_components.values();
        strokes
            .map(|s| match s.as_ref() {
                Stroke::BrushStroke(s) => s.texture,
                _ => panic!("not a brush stroke"),
            })
            .collect()
    };
    let mut engine = Engine::default();
    engine.config.pens_config.brush_config.style = BrushStyle::Textured;
    engine.config.pens_config.brush_config.texture = BrushTexture::Bristles;
    engine.config.pens_config.eraser_config.style = EraserStyle::SplitCollidingStrokes;
    draw(&mut engine, 100.0, 0.0);
    let pos = Element::new(vector![250.0, 100.0], 0.5);
    engine.pen_down(PenButton::Eraser, pos, at(1000.0));
    let _ = engine.pen_up(pos, at(1010.0));
    let bytes = engine.take_snapshot().save_as_rnote_bytes().unwrap();
    let loaded = EngineSnapshot::load_from_rnote_bytes(&bytes).unwrap();
    assert_eq!(textures(&loaded), [BrushTexture::Bristles; 2]);
}

#[test]
fn a_curved_stroke_ends_where_the_pen_was_lifted() {
    for points in [2, 3, 4, 5, 30] {
        let mut engine = Engine::default();
        engine.config.pens_config.brush_config.builder_type = PenPathBuilderType::Curved;
        let element = |i: usize| Element::new(vector![100.0 + i as f64 * 7.0, 100.0], 0.5);
        engine.pen_down(PenButton::None, element(0), at(0.0));
        for i in 1..points - 1 {
            let _ = engine.pen_move(element(i), at(i as f64 * 8.0));
        }
        let _ = engine.pen_up(element(points - 1), at(500.0));
        let snapshot = engine.take_snapshot();
        let stroke = snapshot.stroke_components.values().next().unwrap();
        let Stroke::BrushStroke(stroke) = stroke.as_ref() else {
            panic!("not a brush stroke");
        };
        let end = stroke.path.segments.last().unwrap().end().pos;
        assert_eq!(end, element(points - 1).pos, "{points} points");
    }
}

#[test]
fn pattern_width_is_only_written_when_it_was_changed() {
    let mut engine = Engine::default();
    let json = |e: &Engine| serde_json::to_value(e.document.config).unwrap();
    assert!(json(&engine)["background"].get("pattern_width").is_none());
    let mut config = engine.document.config;
    config.background.pattern_width = 99.0;
    let _ = engine.set_document_config(config);
    assert_eq!(json(&engine)["background"]["pattern_width"], 4.0);
}

#[test]
fn pages_that_fit_are_centred_and_wide_ones_can_be_scrolled() {
    use ink_engine::document::Layout;
    let mut engine = Engine::default();
    let _ = engine.set_view_size(vector![2000.0, 900.0], 1.0);
    let _ = engine.set_layout(Layout::FixedSize);
    let margins = |engine: &Engine| {
        let bounds = engine.camera.transform_bounds(engine.document.bounds());
        (bounds.mins[0], 2000.0 - bounds.maxs[0])
    };
    let (left, right) = margins(&engine);
    assert!((left - right).abs() < 1e-9 && left > 0.0);
    // Can not be pushed aside, and stays centred while zooming out
    let _ = engine.set_view_offset(vector![-500.0, 0.0]);
    let _ = engine.zoom_around(0.5, vector![10.0, 10.0]);
    let (left, right) = margins(&engine);
    assert!((left - right).abs() < 1e-9);
    // Too wide for the view: free movement
    let _ = engine.zoom_around(4.0, vector![1000.0, 400.0]);
    let _ = engine.set_view_offset(vector![700.0, 0.0]);
    assert_eq!(engine.camera.offset()[0], 700.0);
}
