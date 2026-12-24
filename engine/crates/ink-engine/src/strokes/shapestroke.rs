// Imports
use super::Content;
use super::content::{CONTENT_HIGHLIGHT_COLOR, HIGHLIGHT_BOUNDS_THRESHOLD_AREA};
use ink_compose::Style;
use ink_compose::ext::AabbExt;
use ink_compose::scene::Scene;
use ink_compose::shapes::{Shape, Shapeable};
use ink_compose::style::Composer;
use ink_compose::transform::Transformable;
use p2d::bounding_volume::{Aabb, BoundingVolume};
use piet::RenderContext;
use serde::{Deserialize, Serialize};

#[derive(Default, Debug, Clone, Serialize, Deserialize)]
#[serde(default, rename = "shapestroke")]
pub struct ShapeStroke {
    #[serde(rename = "shape")]
    pub shape: Shape,
    #[serde(rename = "style")]
    pub style: Style,
    #[serde(skip)]
    // since the shape can have many hitboxes, we store them and update them when the stroke geometry changes
    hitboxes: Vec<Aabb>,
}

impl Content for ShapeStroke {
    fn draw_highlight(&self, scene: &mut Scene, total_zoom: f64) {
        const PATH_HIGHLIGHT_MIN_STROKE_WIDTH: f64 = 5.0;
        let bounds = self.bounds();

        if bounds.scale(total_zoom).volume() < HIGHLIGHT_BOUNDS_THRESHOLD_AREA {
            scene.fill(bounds.to_kurbo_rect(), &CONTENT_HIGHLIGHT_COLOR);
        } else {
            scene.stroke_styled(
                self.shape.outline_path(),
                &CONTENT_HIGHLIGHT_COLOR,
                (PATH_HIGHLIGHT_MIN_STROKE_WIDTH / total_zoom)
                    .max(self.style.stroke_width() + 10.0 / total_zoom),
                &piet::StrokeStyle::new()
                    .line_join(piet::LineJoin::Round)
                    .line_cap(piet::LineCap::Round),
            );
        }
    }

    fn update_geometry(&mut self) {
        let width = self.style.stroke_width();

        self.hitboxes = self
            .shape
            .hitboxes()
            .into_iter()
            .map(|hitbox| hitbox.loosened(width * 0.5))
            .collect();
    }
}

impl Shapeable for ShapeStroke {
    fn bounds(&self) -> Aabb {
        match &self.style {
            Style::Smooth(options) => self.shape.composed_bounds(options),
            Style::Rough(options) => self.shape.composed_bounds(options),
            Style::Textured(_) => self
                .shape
                .composed_bounds(&super::smooth_fallback(&self.style)),
        }
    }

    fn hitboxes(&self) -> Vec<Aabb> {
        self.hitboxes.clone()
    }

    fn outline_path(&self) -> kurbo::BezPath {
        self.shape.outline_path()
    }
}

impl Transformable for ShapeStroke {
    fn translate(&mut self, offset: na::Vector2<f64>) {
        self.shape.translate(offset);
    }

    fn rotate(&mut self, angle: f64, center: na::Point2<f64>) {
        self.shape.rotate(angle, center);
    }

    fn scale(&mut self, scale: na::Vector2<f64>) {
        self.shape.scale(scale);
        self.style
            .set_stroke_width(self.style.stroke_width() * super::stroke_width_scale(scale));
    }
}

impl ShapeStroke {
    pub fn new(shape: Shape, style: Style) -> Self {
        let mut shapestroke = Self {
            shape,
            style,
            hitboxes: vec![],
        };
        shapestroke.update_geometry();
        shapestroke
    }

    pub fn draw(&self, scene: &mut Scene) {
        match &self.style {
            Style::Smooth(options) => self.shape.draw_composed(scene, options),
            Style::Rough(options) => self.shape.draw_composed(scene, options),
            Style::Textured(_) => self
                .shape
                .draw_composed(scene, &super::smooth_fallback(&self.style)),
        }
    }
}
