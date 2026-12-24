// Imports
use crate::engine::EngineView;
use ink_compose::scene::Scene;
use p2d::bounding_volume::Aabb;

/// Types that show something on top of the document, in document coordinates.
pub trait DrawableOnDoc {
    /// The covered area. None if nothing is shown.
    fn bounds_on_doc(&self, engine_view: &EngineView) -> Option<Aabb>;

    fn draw_on_doc(&self, cx: &mut Scene, engine_view: &EngineView) -> anyhow::Result<()>;
}
