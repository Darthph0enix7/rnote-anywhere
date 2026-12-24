// Imports
use ink_compose::ext::AabbExt;
use ink_compose::scene::Scene;
use ink_compose::{color, shapes::Shapeable};
use p2d::bounding_volume::BoundingVolume;
use piet::RenderContext;

pub(crate) const CONTENT_HIGHLIGHT_COLOR: piet::Color = color::GNOME_BLUES[1].with_a8(96);

/// Below this area in surface pixels, the highlight fills the bounds instead of tracing the outline.
pub(crate) const HIGHLIGHT_BOUNDS_THRESHOLD_AREA: f64 = 100.0;

/// Types that are content.
pub trait Content: Shapeable {
    /// Draw the content highlight. Used when indicating a selection.
    ///
    /// `total_zoom` is the zoom-factor of the surface that the highlight gets drawn on.
    fn draw_highlight(&self, scene: &mut Scene, total_zoom: f64) {
        const HIGHLIGHT_STROKE_WIDTH: f64 = 1.5;
        let bounds = self.bounds();

        if bounds.scale(total_zoom).volume() < HIGHLIGHT_BOUNDS_THRESHOLD_AREA {
            scene.fill(bounds.to_kurbo_rect(), &CONTENT_HIGHLIGHT_COLOR);
        } else {
            scene.stroke_styled(
                self.outline_path(),
                &CONTENT_HIGHLIGHT_COLOR,
                HIGHLIGHT_STROKE_WIDTH / total_zoom,
                &piet::StrokeStyle::new()
                    .line_join(piet::LineJoin::Round)
                    .line_cap(piet::LineCap::Round),
            );
        }
    }

    /// Update the content geometry, possibly regenerating internally stored state.
    ///
    /// Must be called after the stroke has been (geometrically) modified or transformed.
    fn update_geometry(&mut self) {}
}
