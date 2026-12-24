// Imports
use super::PenStyle;
use crate::engine::{EngineView, EngineViewMut, StrokeContent};
use crate::{DrawableOnDoc, WidgetFlags};
use ink_compose::EventResult;
use ink_compose::penevent::{PenEvent, PenProgress};
use ink_compose::time::Instant;

/// What a pen puts into the clipboard. The platform adds further formats, such as images.
#[derive(Debug, Clone)]
pub enum ClipboardContent {
    Strokes(StrokeContent),
    Text(String),
}

/// Types that are pens.
pub trait PenBehaviour: DrawableOnDoc {
    // The pen style.
    fn style(&self) -> PenStyle;

    /// Update the pen and pen config state with the state from the engine.
    fn update_state(&mut self, _engine_view: &mut EngineViewMut) -> WidgetFlags {
        WidgetFlags::default()
    }

    /// Handle a pen event.
    fn handle_event(
        &mut self,
        event: PenEvent,
        now: Instant,
        engine_view: &mut EngineViewMut,
    ) -> (EventResult<PenProgress>, WidgetFlags);

    /// Handle a requested animation frame.
    ///
    /// Can request another frame using `EngineViewMut#animation.claim_frame()`.
    fn handle_animation_frame(&mut self, _now: Instant, _engine_view: &mut EngineViewMut) {}

    /// The content to copy. None if there is nothing to copy.
    fn clipboard_content(&self, _engine_view: &EngineView) -> Option<ClipboardContent> {
        None
    }

    /// The content to copy, removing it from the document.
    fn cut_clipboard_content(
        &mut self,
        _now: Instant,
        _engine_view: &mut EngineViewMut,
    ) -> (Option<ClipboardContent>, WidgetFlags) {
        (None, WidgetFlags::default())
    }
}
