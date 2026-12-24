// Imports
use super::Content;
use super::bristles::{self, BrushTexture};
use super::content::{CONTENT_HIGHLIGHT_COLOR, HIGHLIGHT_BOUNDS_THRESHOLD_AREA};
use ink_compose::ext::AabbExt;
use ink_compose::penpath::{Element, Segment};
use ink_compose::scene::Scene;
use ink_compose::shapes::Shapeable;
use ink_compose::style::Composer;
use ink_compose::transform::Transformable;
use ink_compose::{PenPath, Style};
use p2d::bounding_volume::{Aabb, BoundingVolume};
use piet::RenderContext;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename = "brushstroke")]
pub struct BrushStroke {
    #[serde(rename = "path")]
    pub path: PenPath,
    #[serde(default, rename = "style")]
    pub style: Style,
    /// How the textured style is drawn. Our own addition, which desktop Rnote ignores.
    #[serde(
        default,
        rename = "texture",
        skip_serializing_if = "BrushTexture::is_dots"
    )]
    pub texture: BrushTexture,
    // since the path can have many hitboxes, we store them here and update them when the stroke geometry changes
    #[serde(skip)]
    hitboxes: Vec<Aabb>,
}

impl Content for BrushStroke {
    fn draw_highlight(&self, scene: &mut Scene, total_zoom: f64) {
        const PATH_HIGHLIGHT_MIN_STROKE_WIDTH: f64 = 5.0;
        let bounds = self.bounds();

        if bounds.scale(total_zoom).volume() < HIGHLIGHT_BOUNDS_THRESHOLD_AREA {
            scene.fill(bounds.to_kurbo_rect(), &CONTENT_HIGHLIGHT_COLOR);
        } else {
            scene.stroke_styled(
                self.outline_path(),
                &CONTENT_HIGHLIGHT_COLOR,
                (PATH_HIGHLIGHT_MIN_STROKE_WIDTH / total_zoom)
                    .max(self.style.stroke_width() + 3.0 / total_zoom),
                &piet::StrokeStyle::new()
                    .line_join(piet::LineJoin::Round)
                    .line_cap(piet::LineCap::Round),
            );
        }
    }

    fn update_geometry(&mut self) {
        let stroke_width = self.style.stroke_width();

        self.hitboxes = self
            .path
            .hitboxes()
            .into_iter()
            .map(|hb| hb.loosened(stroke_width * 0.5))
            .collect();
    }
}

impl Shapeable for BrushStroke {
    fn bounds(&self) -> Aabb {
        match &self.style {
            Style::Smooth(options) => self.path.composed_bounds(options),
            Style::Rough(_) => self
                .path
                .composed_bounds(&super::smooth_fallback(&self.style)),
            Style::Textured(options) => self.path.composed_bounds(options),
        }
    }

    fn hitboxes(&self) -> Vec<Aabb> {
        self.hitboxes.clone()
    }

    fn outline_path(&self) -> kurbo::BezPath {
        self.path.outline_path()
    }
}

impl Transformable for BrushStroke {
    fn translate(&mut self, offset: na::Vector2<f64>) {
        self.path.translate(offset);
    }

    fn rotate(&mut self, angle: f64, center: na::Point2<f64>) {
        self.path.rotate(angle, center);
    }

    fn scale(&mut self, scale: na::Vector2<f64>) {
        self.path.scale(scale);
        self.style
            .set_stroke_width(self.style.stroke_width() * super::stroke_width_scale(scale));
    }
}

impl BrushStroke {
    pub fn new(start: Element, style: Style) -> Self {
        Self::from_penpath(PenPath::new(start), style)
    }

    /// Construct from the given pen path and style.
    pub fn from_penpath(path: PenPath, style: Style) -> Self {
        let mut new_brushstroke = Self {
            path,
            style,
            texture: BrushTexture::default(),
            hitboxes: vec![],
        };
        new_brushstroke.update_geometry();
        new_brushstroke
    }

    pub fn with_texture(mut self, texture: BrushTexture) -> Self {
        self.texture = texture;
        self
    }

    pub fn extend_w_segments(&mut self, segments: impl IntoIterator<Item = Segment>) {
        self.path.extend(segments);
    }

    /// Replace the current path with the given new one. the new path must not be empty.
    pub fn replace_path(&mut self, path: PenPath) {
        self.path = path;
        self.update_geometry();
    }

    pub fn draw(&self, scene: &mut Scene) {
        match &self.style {
            Style::Smooth(options) => self.path.draw_composed(scene, options),
            Style::Rough(_) => self
                .path
                .draw_composed(scene, &super::smooth_fallback(&self.style)),
            Style::Textured(options) => match self.texture {
                BrushTexture::Dots => self.path.draw_composed(scene, options),
                BrushTexture::Bristles => bristles::draw(&self.path, options, scene),
            },
        }
    }
}
