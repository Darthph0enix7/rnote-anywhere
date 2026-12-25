//! Shapes, selection and utility tools through the public engine interface.

use ink_compose::builders::ShapeBuilderType;
use ink_compose::penevent::{KeyboardKey, ModifierKey};
use ink_compose::penpath::Element;
use ink_compose::shapes::Shapeable;
use ink_compose::time::Instant;
use ink_engine::pens::pensconfig::selectorconfig::SelectorStyle;
use ink_engine::pens::pensconfig::shaperconfig::ShaperStyle;
use ink_engine::pens::pensconfig::toolsconfig::ToolStyle;
use ink_engine::pens::{ClipboardContent, PenStyle};
use ink_engine::{Engine, EngineSnapshot, PenButton};
use nalgebra::vector;
use parry2d_f64::bounding_volume::Aabb;

/// Drives the engine with a clock that always advances.
struct Pen {
    engine: Engine,
    millis: f64,
}

impl Pen {
    fn new(style: PenStyle) -> Self {
        let mut engine = Engine::default();
        let _ = engine.set_view_size(vector![1280.0, 800.0], 1.0);
        let _ = engine.change_pen_style(style, Instant::default());
        Self {
            engine,
            millis: 0.0,
        }
    }

    fn now(&mut self) -> Instant {
        self.millis += 8.0;
        Instant::from_millis_f64(self.millis)
    }

    fn down(&mut self, button: PenButton, x: f64, y: f64) -> bool {
        let now = self.now();
        let element = Element::new(vector![x, y], 0.5);
        self.engine.pen_down(button, element, now).0
    }

    fn to(&mut self, x: f64, y: f64) {
        let now = self.now();
        let _ = self.engine.pen_move(Element::new(vector![x, y], 0.5), now);
    }

    fn up(&mut self, x: f64, y: f64) {
        let now = self.now();
        let _ = self.engine.pen_up(Element::new(vector![x, y], 0.5), now);
    }

    fn drag(&mut self, points: &[(f64, f64)]) {
        assert!(self.down(PenButton::None, points[0].0, points[0].1));
        for pair in points.windows(2) {
            let (a, b) = (vector![pair[0].0, pair[0].1], vector![pair[1].0, pair[1].1]);
            for i in 1..=10 {
                let p = a.lerp(&b, f64::from(i) / 10.0);
                self.to(p[0], p[1]);
            }
        }
        let end = points[points.len() - 1];
        self.up(end.0, end.1);
    }

    fn style(&mut self, style: PenStyle) {
        let now = self.now();
        let _ = self.engine.change_pen_style(style, now);
    }

    fn key(&mut self, key: KeyboardKey) -> bool {
        let now = self.now();
        self.engine.key_pressed(key, now).0
    }

    /// Bounds of all strokes that are not deleted, sorted by position.
    fn strokes(&self) -> Vec<Aabb> {
        let snapshot = self.engine.take_snapshot();
        let mut all: Vec<_> = (snapshot.stroke_components.values())
            .map(|s| s.bounds())
            .collect();
        all.sort_by(|a, b| a.mins[0].total_cmp(&b.mins[0]));
        all
    }

    fn selected(&self) -> usize {
        self.engine.selection_keys().len()
    }

    /// Two rectangles, from 100 to 200 and from 300 to 400.
    fn with_two_shapes() -> Self {
        let mut pen = Self::new(PenStyle::Shaper);
        pen.engine.config.pens_config.shaper_config.builder_type = ShapeBuilderType::Rectangle;
        pen.drag(&[(100.0, 100.0), (200.0, 200.0)]);
        pen.drag(&[(300.0, 100.0), (400.0, 200.0)]);
        assert_eq!(pen.strokes().len(), 2);
        pen.style(PenStyle::Selector);
        pen
    }

    fn select_first(&mut self) {
        self.drag(&[(80.0, 80.0), (220.0, 220.0)]);
        assert_eq!(self.selected(), 1);
    }
}

fn close(a: f64, b: f64) -> bool {
    (a - b).abs() < 1e-6
}

const BUILDERS: [ShapeBuilderType; 13] = [
    ShapeBuilderType::Arrow,
    ShapeBuilderType::Line,
    ShapeBuilderType::Rectangle,
    ShapeBuilderType::Grid,
    ShapeBuilderType::CoordSystem2D,
    ShapeBuilderType::CoordSystem3D,
    ShapeBuilderType::QuadrantCoordSystem2D,
    ShapeBuilderType::Ellipse,
    ShapeBuilderType::FociEllipse,
    ShapeBuilderType::QuadBez,
    ShapeBuilderType::CubBez,
    ShapeBuilderType::Polyline,
    ShapeBuilderType::Polygon,
];

#[test]
fn every_shape_in_both_styles_can_be_drawn_and_saved() {
    for builder in BUILDERS {
        for style in [ShaperStyle::Smooth, ShaperStyle::Rough] {
            let mut pen = Pen::new(PenStyle::Shaper);
            pen.engine.config.pens_config.shaper_config.builder_type = builder;
            pen.engine.config.pens_config.shaper_config.style = style;
            // Enough contacts for shapes with several steps. The last two finish polygons.
            let points = [
                (100.0, 100.0),
                (300.0, 140.0),
                (320.0, 300.0),
                (150.0, 320.0),
                (150.0, 320.0),
            ];
            for contact in points.windows(2) {
                pen.drag(contact);
                if !pen.strokes().is_empty() {
                    break;
                }
                assert!(!pen.engine.pen_overlay().is_empty(), "{builder:?} preview");
            }
            assert!(!pen.strokes().is_empty(), "{builder:?} {style:?}");
            let bytes = pen.engine.take_snapshot().save_as_rnote_bytes().unwrap();
            let loaded = EngineSnapshot::load_from_rnote_bytes(&bytes).unwrap();
            assert_eq!(loaded.stroke_components.len(), pen.strokes().len());
        }
    }
}

#[test]
fn ctrl_switches_constraints() {
    let square = |ctrl: bool| {
        let mut pen = Pen::new(PenStyle::Shaper);
        pen.engine.config.pens_config.shaper_config.builder_type = ShapeBuilderType::Rectangle;
        if ctrl {
            pen.engine.modifier_keys.insert(ModifierKey::KeyboardCtrl);
        }
        pen.drag(&[(100.0, 100.0), (300.0, 280.0)]);
        let size = pen.strokes()[0].extents();
        close(size[0], size[1])
    };
    assert!(!square(false));
    assert!(square(true));
}

#[test]
fn escape_finishes_a_polyline_and_cancels_other_shapes() {
    let mut pen = Pen::new(PenStyle::Shaper);
    pen.engine.config.pens_config.shaper_config.builder_type = ShapeBuilderType::QuadBez;
    pen.drag(&[(100.0, 100.0), (200.0, 100.0)]);
    assert!(!pen.engine.pen_overlay().is_empty());
    assert!(pen.key(KeyboardKey::Escape));
    assert!(pen.engine.pen_overlay().is_empty());
    assert!(pen.strokes().is_empty());

    pen.engine.config.pens_config.shaper_config.builder_type = ShapeBuilderType::Polyline;
    pen.drag(&[(100.0, 100.0), (200.0, 100.0)]);
    assert!(!pen.engine.pen_overlay().is_empty());
    assert!(pen.key(KeyboardKey::Escape));
    assert!(pen.engine.pen_overlay().is_empty());
    assert_eq!(pen.strokes().len(), 1);
}

#[test]
fn a_gesture_discards_an_unfinished_shape() {
    let mut pen = Pen::new(PenStyle::Shaper);
    pen.down(PenButton::None, 100.0, 100.0);
    pen.to(200.0, 200.0);
    let now = pen.now();
    let _ = pen.engine.pen_discard(now);
    assert!(pen.strokes().is_empty() && !pen.engine.pen_is_down());
    assert!(pen.engine.pen_overlay().is_empty());
}

#[test]
fn snapping_puts_corners_on_the_grid() {
    let mut pen = Pen::new(PenStyle::Shaper);
    pen.engine.config.snap_positions = true;
    pen.engine.config.pens_config.shaper_config.builder_type = ShapeBuilderType::Rectangle;
    pen.engine.document.config.background.pattern_size = vector![32.0, 32.0];
    pen.drag(&[(130.0, 130.0), (250.0, 190.0)]);
    let bounds = pen.strokes()[0];
    let center = bounds.center();
    assert!(close(center[0], (128.0 + 256.0) / 2.0), "{bounds:?}");
    assert!(close(center[1], (128.0 + 192.0) / 2.0), "{bounds:?}");
}

#[test]
fn all_selection_modes_find_the_right_strokes() {
    let selected = |style, path: &[(f64, f64)]| {
        let mut pen = Pen::with_two_shapes();
        pen.engine.config.pens_config.selector_config.style = style;
        pen.drag(path);
        pen.selected()
    };
    let around_first = [(80.0, 80.0), (220.0, 80.0), (220.0, 220.0), (80.0, 220.0)];
    assert_eq!(selected(SelectorStyle::Polygon, &around_first), 1);
    assert_eq!(
        selected(SelectorStyle::Rectangle, &[(80.0, 80.0), (420.0, 220.0)]),
        2
    );
    // Only touching is not enough for a rectangle, but for a path
    assert_eq!(
        selected(SelectorStyle::Rectangle, &[(150.0, 80.0), (420.0, 220.0)]),
        1
    );
    let through = [(80.0, 150.0), (420.0, 150.0)];
    assert_eq!(selected(SelectorStyle::IntersectingPath, &through), 2);
    assert_eq!(
        selected(SelectorStyle::Single, &[(100.0, 150.0), (100.0, 150.0)]),
        1
    );
    assert_eq!(
        selected(SelectorStyle::Single, &[(250.0, 150.0), (250.0, 150.0)]),
        0
    );
}

#[test]
fn a_selection_can_be_moved_resized_and_rotated_and_each_is_one_undo_step() {
    let mut pen = Pen::with_two_shapes();
    pen.select_first();
    let original = pen.strokes()[0];

    pen.drag(&[(150.0, 150.0), (150.0, 350.0)]);
    let moved = pen.strokes()[0];
    assert!(close(moved.mins[1] - original.mins[1], 200.0), "{moved:?}");
    assert!(close(moved.extents()[1], original.extents()[1]));

    // The handle lies outside of the bottom right corner
    let corner = (moved.maxs[0] + 5.0, moved.maxs[1] + 5.0);
    pen.drag(&[corner, (corner.0 + 50.0, corner.1 + 100.0)]);
    let resized = pen.strokes()[0];
    assert!((resized.extents()[1] - moved.extents()[1] - 100.0).abs() < 3.0);
    assert!((resized.extents()[0] - moved.extents()[0] - 50.0).abs() < 3.0);

    let (center, right) = (resized.center(), resized.maxs[0] + 5.0);
    pen.drag(&[(right, center[1]), (center[0], center[1] + 200.0)]);
    let rotated = pen.strokes()[0];
    assert!(
        (rotated.extents()[0] - resized.extents()[1]).abs() < 3.0,
        "{rotated:?}"
    );

    for expected in [resized, moved, original] {
        let now = pen.now();
        let _ = pen.engine.undo(now);
        let bounds = pen.strokes()[0];
        assert!(
            (bounds.mins - expected.mins).norm() < 1e-6,
            "{bounds:?} {expected:?}"
        );
        assert!(
            (bounds.maxs - expected.maxs).norm() < 1e-6,
            "{bounds:?} {expected:?}"
        );
    }
    assert_eq!(pen.strokes().len(), 2);
}

#[test]
fn keys_and_commands_act_on_the_selection() {
    let mut pen = Pen::with_two_shapes();
    pen.engine.modifier_keys.insert(ModifierKey::KeyboardCtrl);
    assert!(pen.key(KeyboardKey::Unicode('a')));
    assert_eq!(pen.selected(), 2);
    assert!(pen.key(KeyboardKey::Unicode('d')));
    assert_eq!((pen.strokes().len(), pen.selected()), (4, 2));
    pen.engine.modifier_keys.clear();
    assert!(pen.key(KeyboardKey::Delete));
    assert_eq!((pen.strokes().len(), pen.selected()), (2, 0));

    pen.select_first();
    assert!(pen.key(KeyboardKey::Escape));
    assert_eq!((pen.strokes().len(), pen.selected()), (2, 0));
    assert!(pen.engine.clipboard_content().is_none());

    pen.select_first();
    let now = pen.now();
    let (content, _) = pen.engine.cut_clipboard_content(now);
    let Some(ClipboardContent::Strokes(content)) = content else {
        panic!("nothing was cut");
    };
    assert_eq!((content.strokes.len(), pen.strokes().len()), (1, 1));
    let now = pen.now();
    let _ = pen.engine.undo(now);
    assert_eq!(pen.strokes().len(), 2);
}

#[test]
fn choosing_another_pen_ends_the_selection() {
    let mut pen = Pen::with_two_shapes();
    pen.select_first();
    pen.style(PenStyle::Brush);
    assert_eq!(pen.selected(), 0);
    assert!(pen.engine.pen_overlay().is_empty());
}

#[test]
fn a_side_button_changes_the_pen_for_one_stroke_only() {
    let mut pen = Pen::with_two_shapes();
    pen.style(PenStyle::Brush);
    assert!(pen.down(PenButton::StylusPrimary, 100.0, 80.0));
    assert_eq!(pen.engine.pen_style(), PenStyle::Eraser);
    pen.to(100.0, 150.0);
    pen.up(100.0, 150.0);
    assert_eq!(pen.strokes().len(), 1);
    assert_eq!(pen.engine.pen_style(), PenStyle::Brush);
    pen.drag(&[(500.0, 300.0), (600.0, 300.0)]);
    assert_eq!(pen.strokes().len(), 2);
}

#[test]
fn the_eraser_end_erases_and_the_tip_writes_afterwards() {
    let mut pen = Pen::with_two_shapes();
    pen.style(PenStyle::Brush);
    assert!(pen.down(PenButton::Eraser, 100.0, 150.0));
    pen.up(100.0, 150.0);
    assert_eq!(pen.strokes().len(), 1);
    pen.drag(&[(500.0, 300.0), (600.0, 300.0)]);
    assert_eq!(pen.strokes().len(), 2);
    assert_eq!(pen.engine.pen_style(), PenStyle::Brush);
}

#[test]
fn vertical_space_moves_only_what_is_below() {
    let mut pen = Pen::new(PenStyle::Shaper);
    pen.engine.config.pens_config.shaper_config.builder_type = ShapeBuilderType::Rectangle;
    pen.drag(&[(100.0, 100.0), (200.0, 150.0)]);
    pen.drag(&[(300.0, 400.0), (400.0, 450.0)]);
    let before = pen.strokes();
    pen.style(PenStyle::Tools);
    pen.engine.config.pens_config.tools_config.style = ToolStyle::VerticalSpace;
    pen.drag(&[(250.0, 300.0), (250.0, 420.0)]);
    let after = pen.strokes();
    assert!(close(after[0].mins[1], before[0].mins[1]));
    assert!(
        close(after[1].mins[1] - before[1].mins[1], 120.0),
        "{after:?}"
    );
    let now = pen.now();
    let _ = pen.engine.undo(now);
    assert!(close(pen.strokes()[1].mins[1], before[1].mins[1]));
}

#[test]
fn hand_and_zoom_tools_change_the_view_only() {
    let mut pen = Pen::with_two_shapes();
    pen.style(PenStyle::Tools);
    pen.engine.config.pens_config.tools_config.style = ToolStyle::OffsetCamera;
    let before = pen.engine.camera.offset();
    assert!(pen.down(PenButton::None, 400.0, 400.0));
    pen.to(400.0, 300.0);
    pen.up(400.0, 300.0);
    assert!((pen.engine.camera.offset() - before)[1] > 50.0);

    pen.engine.config.pens_config.tools_config.style = ToolStyle::Zoom;
    let zoom = pen.engine.camera.total_zoom();
    assert!(pen.down(PenButton::None, 400.0, 400.0));
    pen.to(400.0, 360.0);
    pen.up(400.0, 360.0);
    assert!(pen.engine.camera.total_zoom() > zoom);
    assert_eq!(pen.strokes().len(), 2);
}

#[test]
fn the_laser_fades_and_leaves_nothing() {
    let mut pen = Pen::new(PenStyle::Tools);
    pen.engine.config.pens_config.tools_config.style = ToolStyle::Laser;
    pen.drag(&[(100.0, 100.0), (300.0, 100.0)]);
    assert!(!pen.engine.pen_overlay().is_empty());
    assert!(pen.engine.needs_animation_frame());
    let mut frames = 0;
    while {
        let now = pen.now();
        pen.engine.animation_frame(now)
    } {
        frames += 1;
        assert!(frames < 1000);
    }
    assert!(frames > 50);
    assert!(pen.engine.pen_overlay().is_empty());
    assert!(pen.strokes().is_empty() && !pen.engine.can_undo());
}

#[test]
fn a_cleared_document_can_be_restored() {
    let mut pen = Pen::with_two_shapes();
    pen.select_first();
    let now = pen.now();
    let _ = pen.engine.clear_document(now);
    assert_eq!((pen.strokes().len(), pen.selected()), (0, 0));
    let now = pen.now();
    let _ = pen.engine.undo(now);
    assert_eq!(pen.strokes().len(), 2);
}

#[test]
fn the_debugging_view_counts_and_shows_trashed_strokes() {
    let mut pen = Pen::with_two_shapes();
    let _ = (pen.engine).set_view_size(nalgebra::vector![2000.0, 2000.0], 1.0);
    let before = pen.engine.debug_statistics();
    assert_eq!((before.total, before.trashed), (2, 0));
    assert!(!pen.engine.debug_overlay().is_empty());
    let now = pen.now();
    let _ = pen.engine.clear_document(now);
    let after = pen.engine.debug_statistics();
    assert_eq!((after.total, after.trashed), (2, 2));
}
