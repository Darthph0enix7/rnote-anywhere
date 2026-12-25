//! Shows bounds, hitboxes and positions, for finding problems. Same colours as upstream.

// Imports
use super::Engine;
use crate::strokes::Stroke;
use ink_compose::Color;
use ink_compose::ext::AabbExt;
use ink_compose::scene::Scene;
use ink_compose::shapes::Shapeable;
use p2d::bounding_volume::{Aabb, BoundingVolume};
use piet::RenderContext;
use std::collections::HashSet;

const POSITION: Color = color(1.0, 0.0, 0.0, 1.0);
const HITBOX: Color = color(0.0, 0.8, 0.2, 0.5);
const STROKE_BOUNDS: Color = color(0.0, 0.8, 0.8, 1.0);
const PEN_BOUNDS: Color = color(1.0, 0.0, 0.8, 1.0);
const DOCUMENT_BOUNDS: Color = color(0.8, 0.0, 0.8, 1.0);
/// Trashed strokes are normally hidden, so they are shown faintly.
const TRASHED_OPACITY: f64 = 0.2;

const fn color(r: f64, g: f64, b: f64, a: f64) -> Color {
    Color { r, g, b, a }
}

/// Numbers of strokes.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Statistics {
    pub total: usize,
    pub in_viewport: usize,
    pub selected: usize,
    pub trashed: usize,
}

pub(super) fn statistics(engine: &Engine) -> Statistics {
    let store = &engine.store;
    Statistics {
        total: store.keys_unordered().len(),
        in_viewport: store
            .keys_unordered_intersecting_bounds(engine.camera.viewport())
            .len(),
        selected: store.selection_keys_unordered().len(),
        trashed: store.trashed_keys_unordered().len(),
    }
}

pub(super) fn draw(engine: &Engine, pen_bounds: Option<Aabb>) -> Scene {
    let mut scene = Scene::new();
    let line = 1.0 / engine.camera.total_zoom();
    let viewport = engine.camera.viewport();
    let mut outline = |scene: &mut Scene, bounds: Aabb, color: Color| {
        scene.stroke(bounds.to_kurbo_rect(), &piet::Color::from(color), line);
    };

    outline(&mut scene, engine.document.bounds(), DOCUMENT_BOUNDS);
    let trashed: HashSet<_> = engine.store.trashed_keys_unordered().into_iter().collect();
    for key in engine.store.keys_unordered_intersecting_bounds(viewport) {
        let Some(stroke) = engine.store.get_stroke_ref(key) else {
            continue;
        };
        let opacity = if trashed.contains(&key) {
            TRASHED_OPACITY
        } else {
            1.0
        };
        let fade = |color: Color| Color {
            a: color.a * opacity,
            ..color
        };
        for hitbox in stroke.hitboxes() {
            outline(&mut scene, hitbox, fade(HITBOX));
        }
        outline(&mut scene, stroke.bounds(), fade(STROKE_BOUNDS));
        if let Stroke::BrushStroke(brushstroke) = stroke {
            for element in brushstroke.path.clone().into_elements() {
                let point =
                    Aabb::from_half_extents(element.pos.into(), na::Vector2::repeat(line * 2.0));
                scene.fill(point.to_kurbo_rect(), &piet::Color::from(fade(POSITION)));
            }
        }
    }
    if let Some(bounds) = pen_bounds.filter(|bounds| bounds.intersects(&viewport)) {
        outline(&mut scene, bounds, PEN_BOUNDS);
    }
    scene
}
