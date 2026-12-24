//! Text editing. TODO: port of upstream's typewriter, waits for the text layout crate.

// Imports
use super::{PenBehaviour, PenStyle};
use crate::engine::{EngineView, EngineViewMut};
use crate::{DrawableOnDoc, WidgetFlags};
use ink_compose::eventresult::{EventPropagation, EventResult};
use ink_compose::penevent::{PenEvent, PenProgress};
use ink_compose::scene::Scene;
use ink_compose::time::Instant;
use p2d::bounding_volume::Aabb;

#[derive(Debug, Default)]
pub struct Typewriter {}

impl PenBehaviour for Typewriter {
    fn style(&self) -> PenStyle {
        PenStyle::Typewriter
    }

    fn handle_event(
        &mut self,
        _event: PenEvent,
        _now: Instant,
        _engine_view: &mut EngineViewMut,
    ) -> (EventResult<PenProgress>, WidgetFlags) {
        let result = EventResult {
            handled: false,
            propagate: EventPropagation::Proceed,
            progress: PenProgress::Idle,
        };
        (result, WidgetFlags::default())
    }
}

impl DrawableOnDoc for Typewriter {
    fn bounds_on_doc(&self, _engine_view: &EngineView) -> Option<Aabb> {
        None
    }

    fn draw_on_doc(&self, _cx: &mut Scene, _engine_view: &EngineView) -> anyhow::Result<()> {
        Ok(())
    }
}
