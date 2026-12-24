//! A recording render context.
//!
//! Upstream draws through [piet::RenderContext] into Cairo. Here the same drawing code records plain
//! commands instead, and each platform replays them with its own canvas.
//!
//! Text and images do not go through this type. They need platform resources and are handled by the
//! engine as separate items.

use kurbo::{Affine, BezPath, Point, Rect, Shape};
use piet::{
    Color, Error, FixedGradient, ImageFormat, InterpolationMode, IntoBrush, LineCap, LineJoin,
    NullImage, NullText, NullTextLayout, RenderContext, StrokeStyle,
};
use std::borrow::Cow;

/// How closely curved shapes are approximated by Bezier paths. The same value piet-cairo uses.
const PATH_TOLERANCE: f64 = 1e-3;

/// A single drawing command.
#[derive(Debug, Clone, PartialEq)]
pub enum DrawCmd {
    /// Push the current transform and clip.
    Save,
    /// Pop the transform and clip.
    Restore,
    /// Multiply the current transform.
    Transform(Affine),
    /// Intersect the clip with a path.
    Clip(BezPath),
    /// Fill a path.
    Fill {
        /// The path.
        path: BezPath,
        /// Color as 0xRRGGBBAA, not premultiplied.
        rgba: u32,
        /// Even-odd instead of non-zero winding.
        even_odd: bool,
    },
    /// Stroke a path.
    Stroke {
        /// The path.
        path: BezPath,
        /// Color as 0xRRGGBBAA, not premultiplied.
        rgba: u32,
        /// Line width.
        width: f64,
        /// Cap, join and dashes.
        style: StrokeStyle,
    },
}

/// Records drawing commands.
#[derive(Debug, Clone)]
pub struct Scene {
    cmds: Vec<DrawCmd>,
    transforms: Vec<Affine>,
    current: Affine,
    unsupported: bool,
    text: TextStub,
}

/// [NullText] implements neither [Debug] nor [Default].
#[derive(Clone)]
struct TextStub(NullText);

impl std::fmt::Debug for TextStub {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("TextStub")
    }
}

/// The brush of a [Scene]. Only solid colors are supported.
#[derive(Debug, Clone)]
pub struct SceneBrush(Color);

impl IntoBrush<Scene> for SceneBrush {
    fn make_brush<'a>(
        &'a self,
        _piet: &mut Scene,
        _bbox: impl FnOnce() -> Rect,
    ) -> Cow<'a, SceneBrush> {
        Cow::Borrowed(self)
    }
}

impl Default for Scene {
    fn default() -> Self {
        Self::new()
    }
}

impl Scene {
    /// An empty scene.
    pub fn new() -> Self {
        Self {
            cmds: Vec::new(),
            transforms: Vec::new(),
            current: Affine::IDENTITY,
            unsupported: false,
            text: TextStub(NullText),
        }
    }

    /// The recorded commands.
    pub fn cmds(&self) -> &[DrawCmd] {
        &self.cmds
    }

    /// Whether nothing was recorded.
    pub fn is_empty(&self) -> bool {
        self.cmds.is_empty()
    }

    /// Consume the scene and return its commands.
    pub fn into_cmds(self) -> Vec<DrawCmd> {
        self.cmds
    }

    fn color(&mut self, brush: &impl IntoBrush<Self>, bbox: Rect) -> u32 {
        brush.make_brush(self, || bbox).0.as_rgba_u32()
    }

    fn push_fill(&mut self, shape: impl Shape, brush: &impl IntoBrush<Self>, even_odd: bool) {
        let path = shape.to_path(PATH_TOLERANCE);
        let rgba = self.color(brush, shape.bounding_box());
        // Fully transparent and empty fills have no effect
        if rgba & 0xff == 0 || path.is_empty() {
            return;
        }
        self.cmds.push(DrawCmd::Fill {
            path,
            rgba,
            even_odd,
        });
    }
}

impl RenderContext for Scene {
    type Brush = SceneBrush;
    type Text = NullText;
    type TextLayout = NullTextLayout;
    type Image = NullImage;

    /// Reports an error if anything was drawn that a scene can not represent.
    fn status(&mut self) -> Result<(), Error> {
        if self.unsupported {
            Err(Error::NotSupported)
        } else {
            Ok(())
        }
    }

    fn solid_brush(&mut self, color: Color) -> Self::Brush {
        SceneBrush(color)
    }

    fn gradient(&mut self, _gradient: impl Into<FixedGradient>) -> Result<Self::Brush, Error> {
        self.unsupported = true;
        Err(Error::NotSupported)
    }

    fn clear(&mut self, _region: impl Into<Option<Rect>>, _color: Color) {
        self.unsupported = true;
    }

    fn stroke(&mut self, shape: impl Shape, brush: &impl IntoBrush<Self>, width: f64) {
        self.stroke_styled(shape, brush, width, &StrokeStyle::new());
    }

    fn stroke_styled(
        &mut self,
        shape: impl Shape,
        brush: &impl IntoBrush<Self>,
        width: f64,
        style: &StrokeStyle,
    ) {
        let path = shape.to_path(PATH_TOLERANCE);
        let rgba = self.color(brush, shape.bounding_box());
        if rgba & 0xff == 0 || path.is_empty() || width <= 0.0 {
            return;
        }
        self.cmds.push(DrawCmd::Stroke {
            path,
            rgba,
            width,
            style: style.clone(),
        });
    }

    fn fill(&mut self, shape: impl Shape, brush: &impl IntoBrush<Self>) {
        self.push_fill(shape, brush, false);
    }

    fn fill_even_odd(&mut self, shape: impl Shape, brush: &impl IntoBrush<Self>) {
        self.push_fill(shape, brush, true);
    }

    fn clip(&mut self, shape: impl Shape) {
        self.cmds.push(DrawCmd::Clip(shape.to_path(PATH_TOLERANCE)));
    }

    fn text(&mut self) -> &mut Self::Text {
        &mut self.text.0
    }

    fn draw_text(&mut self, _layout: &Self::TextLayout, _pos: impl Into<Point>) {
        self.unsupported = true;
    }

    fn save(&mut self) -> Result<(), Error> {
        self.transforms.push(self.current);
        self.cmds.push(DrawCmd::Save);
        Ok(())
    }

    fn restore(&mut self) -> Result<(), Error> {
        self.current = self.transforms.pop().ok_or(Error::StackUnbalance)?;
        self.cmds.push(DrawCmd::Restore);
        Ok(())
    }

    fn finish(&mut self) -> Result<(), Error> {
        if self.transforms.is_empty() {
            self.status()
        } else {
            Err(Error::StackUnbalance)
        }
    }

    fn transform(&mut self, transform: Affine) {
        self.current *= transform;
        self.cmds.push(DrawCmd::Transform(transform));
    }

    fn make_image_with_stride(
        &mut self,
        _width: usize,
        _height: usize,
        _stride: usize,
        _buf: &[u8],
        _format: ImageFormat,
    ) -> Result<Self::Image, Error> {
        self.unsupported = true;
        Err(Error::NotSupported)
    }

    fn draw_image(
        &mut self,
        _image: &Self::Image,
        _dst_rect: impl Into<Rect>,
        _interp: InterpolationMode,
    ) {
        self.unsupported = true;
    }

    fn draw_image_area(
        &mut self,
        _image: &Self::Image,
        _src_rect: impl Into<Rect>,
        _dst_rect: impl Into<Rect>,
        _interp: InterpolationMode,
    ) {
        self.unsupported = true;
    }

    fn capture_image_area(&mut self, _src_rect: impl Into<Rect>) -> Result<Self::Image, Error> {
        self.unsupported = true;
        Err(Error::NotSupported)
    }

    fn blurred_rect(&mut self, _rect: Rect, _blur_radius: f64, _brush: &impl IntoBrush<Self>) {
        self.unsupported = true;
    }

    fn current_transform(&self) -> Affine {
        self.current
    }
}

/// The number a platform uses for a line cap. Part of the drawing protocol, do not renumber.
pub fn line_cap_code(cap: LineCap) -> u8 {
    match cap {
        LineCap::Butt => 0,
        LineCap::Round => 1,
        LineCap::Square => 2,
    }
}

/// The number a platform uses for a line join. Part of the drawing protocol, do not renumber.
pub fn line_join_code(join: LineJoin) -> u8 {
    match join {
        LineJoin::Miter { .. } => 0,
        LineJoin::Round => 1,
        LineJoin::Bevel => 2,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn records_in_order_and_tracks_the_transform() {
        let mut scene = Scene::new();
        scene.save().unwrap();
        scene.transform(Affine::translate((3.0, 4.0)));
        assert_eq!(scene.current_transform(), Affine::translate((3.0, 4.0)));
        scene.fill(Rect::new(0.0, 0.0, 1.0, 1.0), &Color::rgba8(1, 2, 3, 255));
        scene.restore().unwrap();
        scene.finish().unwrap();

        assert_eq!(scene.current_transform(), Affine::IDENTITY);
        assert!(matches!(
            scene.cmds(),
            [
                DrawCmd::Save,
                DrawCmd::Transform(_),
                DrawCmd::Fill {
                    rgba: 0x010203ff,
                    even_odd: false,
                    ..
                },
                DrawCmd::Restore
            ]
        ));
    }

    #[test]
    fn invisible_commands_are_skipped() {
        let mut scene = Scene::new();
        scene.fill(Rect::new(0.0, 0.0, 1.0, 1.0), &Color::TRANSPARENT);
        scene.stroke(Rect::new(0.0, 0.0, 1.0, 1.0), &Color::BLACK, 0.0);
        assert!(scene.is_empty());
    }

    #[test]
    fn unbalanced_and_unsupported_use_is_reported() {
        let mut scene = Scene::new();
        assert!(scene.restore().is_err());
        scene.save().unwrap();
        assert!(scene.finish().is_err());

        let mut scene = Scene::new();
        scene.blurred_rect(Rect::ZERO, 1.0, &Color::BLACK);
        assert!(scene.status().is_err());
    }
}
