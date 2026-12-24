// Imports
use crate::engine::{Animation, EngineConfig};
use crate::{Camera, Document, StrokeStore, WidgetFlags};
use ink_compose::time::Instant;

/// An immutable view into the engine, excluding the penholder.
#[derive(Debug)]
pub struct EngineView<'a> {
    pub config: &'a EngineConfig,
    pub document: &'a Document,
    pub store: &'a StrokeStore,
    pub camera: &'a Camera,
    pub animation: &'a Animation,
}

/// A mutable view into the engine, excluding the penholder.
#[derive(Debug)]
pub struct EngineViewMut<'a> {
    pub config: &'a mut EngineConfig,
    pub document: &'a mut Document,
    pub store: &'a mut StrokeStore,
    pub camera: &'a mut Camera,
    pub animation: &'a mut Animation,
}

impl EngineViewMut<'_> {
    /// Converts itself to the immutable view.
    pub(crate) fn as_im<'m>(&'m self) -> EngineView<'m> {
        EngineView {
            config: self.config,
            document: self.document,
            store: self.store,
            camera: self.camera,
            animation: self.animation,
        }
    }

    /// Finish a modification: fit the document and add a history entry.
    pub(crate) fn record_and_resize(&mut self, now: Instant) -> WidgetFlags {
        let mut widget_flags =
            self.document.resize_autoexpand(self.store, self.camera) | self.store.record(now);
        widget_flags.redraw = true;
        widget_flags
    }
}

macro_rules! engine_view {
    ($engine:ident) => {
        $crate::engine::EngineView {
            config: &$engine.config,
            document: &$engine.document,
            store: &$engine.store,
            camera: &$engine.camera,
            animation: &$engine.animation,
        }
    };
}

macro_rules! engine_view_mut {
    ($engine:ident) => {
        $crate::engine::EngineViewMut {
            config: &mut $engine.config,
            document: &mut $engine.document,
            store: &mut $engine.store,
            camera: &mut $engine.camera,
            animation: &mut $engine.animation,
        }
    };
}

pub(crate) use {engine_view, engine_view_mut};
