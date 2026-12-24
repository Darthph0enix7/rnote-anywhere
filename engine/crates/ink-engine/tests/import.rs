//! Inserting imported pictures.

use ink_compose::shapes::Rectangle;
use ink_compose::time::Instant;
use ink_engine::Engine;
use ink_engine::pens::PenStyle;
use ink_engine::store::chrono_comp::StrokeLayer;
use ink_engine::strokes::{Stroke, VectorImage};
use nalgebra::{point, vector};
use parry2d_f64::bounding_volume::Aabb;

fn page(y: f64, width: f64, height: f64) -> (Stroke, Option<StrokeLayer>) {
    let image = VectorImage {
        svg_data: "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".into(),
        intrinsic_size: vector![width, height],
        rectangle: Rectangle::from_p2d_aabb(Aabb::new(point![0.0, y], point![width, y + height])),
    };
    (Stroke::VectorImage(image), Some(StrokeLayer::Document))
}

fn engine() -> Engine {
    let mut engine = Engine::default();
    let _ = engine.set_view_size(vector![1280.0, 800.0], 1.0);
    engine
}

#[test]
fn imported_pages_are_selected_and_one_undo_step() {
    let mut engine = engine();
    let now = Instant::from_millis_f64(1.0);
    let _ = engine.import_strokes(
        vec![page(0.0, 300.0, 400.0), page(416.0, 300.0, 400.0)],
        false,
        now,
    );
    assert_eq!(engine.selection_keys().len(), 2);
    assert_eq!(engine.pen_style(), PenStyle::Selector);
    assert_eq!(engine.selection_content().unwrap().strokes.len(), 2);
    let _ = engine.undo(now);
    assert_eq!(engine.take_snapshot().stroke_components.len(), 0);
    assert!(!engine.can_undo());
}

#[test]
fn a_document_can_be_adjusted_to_the_pages() {
    let mut engine = engine();
    let pages = (0..3)
        .map(|i| page(400.0 * f64::from(i), 300.0, 400.0))
        .collect();
    let _ = engine.import_strokes(pages, true, Instant::default());
    let format = engine.document.config.format;
    assert_eq!((format.width(), format.height()), (300.0, 400.0));
    assert_eq!(engine.document.bounds().extents(), vector![300.0, 1200.0]);
    assert!(engine.selection_keys().is_empty());
    assert_eq!(engine.pages_with_content(Default::default()).len(), 3);
}

#[test]
fn large_pictures_are_made_to_fit_and_small_ones_keep_their_size() {
    let engine = engine();
    let pos = vector![32.0, 32.0];
    assert_eq!(engine.fit_ratio(vector![100.0, 100.0], pos), 1.0);
    let ratio = engine.fit_ratio(vector![4000.0, 1000.0], pos);
    assert!(ratio > 0.0 && ratio < 0.5);
}
