//! The engine that owns one document. Platforms only talk to this type.

// Imports
use crate::document::{Background, DocumentConfig, Format, Layout};
use crate::engine::{EngineConfig, EngineSnapshot};
use crate::image::ImageBytes;
use crate::pens::{Brush, BrushConfig, Eraser, EraserConfig};
use crate::store::render_comp::RenderChanges;
use crate::store::{StrokeKey, StrokeStore};
use crate::strokes::Stroke;
use crate::{Camera, Document, WidgetFlags};
use ink_compose::PenEvent;
use ink_compose::penpath::Element;
use ink_compose::scene::Scene;
use ink_compose::time::Instant;
use p2d::bounding_volume::BoundingVolume;
use std::collections::HashSet;
use std::sync::Arc;

/// What the pen currently does.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub enum Tool {
    #[default]
    Brush,
    Eraser,
}

#[derive(Debug, Default)]
pub struct Engine {
    pub document: Document,
    pub camera: Camera,
    pub store: StrokeStore,
    pub config: EngineConfig,
    pub brush_config: BrushConfig,
    pub eraser_config: EraserConfig,
    brush: Brush,
    eraser: Eraser,
}

impl Engine {
    /// How far outside of the document a stroke can start.
    const INPUT_OVERSHOOT: f64 = 30.0;

    // Files

    /// Replace the document with the content of a .rnote file. On failure nothing changes.
    pub fn load_rnote(&mut self, bytes: &[u8]) -> anyhow::Result<WidgetFlags> {
        let snapshot = EngineSnapshot::load_from_rnote_bytes(bytes)?;
        Ok(self.load_snapshot(snapshot))
    }

    pub fn load_snapshot(&mut self, snapshot: EngineSnapshot) -> WidgetFlags {
        self.pen_discard();
        // The size belongs to this screen, not to the one the file was saved on
        let size = self.camera.size();
        let scale_factor = self.camera.scale_factor();
        let mut widget_flags = self.store.import_from_snapshot(&snapshot);
        self.document = snapshot.document;
        self.camera = snapshot.camera;
        widget_flags |= self.camera.set_size(size)
            | self.camera.set_scale_factor(scale_factor)
            | self.document.resize_autoexpand(&self.store, &self.camera);
        widget_flags |= self.camera.set_offset(self.camera.offset(), &self.document);
        widget_flags.refresh_ui = true;
        widget_flags.view_modified = true;
        widget_flags
    }

    /// The document as it gets saved: without trashed and unfinished strokes.
    pub fn take_snapshot(&self) -> EngineSnapshot {
        let mut current = self.store.create_history_entry();
        let trashed = self.store.trashed_keys_unordered();
        if !trashed.is_empty() {
            let strokes = Arc::make_mut(&mut current.stroke_components);
            for key in trashed {
                strokes.remove(key);
            }
        }
        EngineSnapshot {
            document: self.document.clone(),
            camera: self.camera.clone(),
            stroke_components: current.stroke_components,
            chrono_components: current.chrono_components,
            chrono_counter: current.chrono_counter,
        }
    }

    // Crash recovery. Pixels make up most of a document and never change, so they are stored once
    // per image, and the rest is small enough to be written often.

    /// Like [Self::take_snapshot], but images have no pixels.
    pub fn take_recovery_snapshot(&self) -> EngineSnapshot {
        let mut snapshot = self.take_snapshot();
        let bitmaps: Vec<_> = snapshot
            .stroke_components
            .iter()
            .filter(|(_, stroke)| matches!(stroke.as_ref(), Stroke::BitmapImage(_)))
            .map(|(key, _)| key)
            .collect();
        if !bitmaps.is_empty() {
            let strokes = Arc::make_mut(&mut snapshot.stroke_components);
            for key in bitmaps {
                if let Some(Stroke::BitmapImage(bitmap)) = strokes.get_mut(key).map(Arc::make_mut) {
                    bitmap.image.data = ImageBytes::default();
                }
            }
        }
        snapshot
    }

    /// The images of the document. Keys stay the same when a recovery snapshot is loaded.
    pub fn bitmap_keys(&self) -> Vec<StrokeKey> {
        self.store
            .stroke_keys_unordered()
            .into_iter()
            .filter(|&key| matches!(self.store.get_stroke_ref(key), Some(Stroke::BitmapImage(_))))
            .collect()
    }

    /// Give an image its pixels back after loading a recovery snapshot. Returns false if they do
    /// not fit. Clears the history, so it must not be used at any other time.
    pub fn restore_pixels(&mut self, key: StrokeKey, pixels: Vec<u8>) -> bool {
        let Some(Stroke::BitmapImage(bitmap)) = self.store.get_stroke_mut(key) else {
            return false;
        };
        bitmap.image.data = ImageBytes::new(pixels);
        let valid = bitmap.image.is_valid();
        self.store.set_rendering_dirty(key);
        let entry = self.store.create_history_entry();
        let _ = self.store.clear_history(entry);
        valid
    }

    pub fn text_keys(&self) -> Vec<StrokeKey> {
        self.store
            .stroke_keys_unordered()
            .into_iter()
            .filter(|&key| matches!(self.store.get_stroke_ref(key), Some(Stroke::TextStroke(_))))
            .collect()
    }

    /// Tell the engine how large the platform draws a text. Clears the history, so it must only be
    /// used directly after loading.
    pub fn set_text_size(&mut self, key: StrokeKey, size: na::Vector2<f64>) {
        if let Some(Stroke::TextStroke(text)) = self.store.get_stroke_mut(key)
            && size.iter().all(|v| v.is_finite())
        {
            text.measured_size = Some(size);
            self.store.update_geometry_for_stroke(key);
            let entry = self.store.create_history_entry();
            let _ = self.store.clear_history(entry);
        }
    }

    // Pen input, in document coordinates

    /// Whether a stroke or an erasing movement is in progress.
    pub fn pen_is_down(&self) -> bool {
        self.brush.is_drawing() || self.eraser.is_erasing()
    }

    /// The pen touched the surface. Returns false if the position is outside of the document.
    pub fn pen_down(&mut self, tool: Tool, element: Element, now: Instant) -> (bool, WidgetFlags) {
        // An unfinished stroke means that the platform lost an event. Keep what was drawn.
        let mut widget_flags = self.pen_finish(now);
        match tool {
            Tool::Brush => {
                if element.filter_by_bounds(self.document.bounds().loosened(Self::INPUT_OVERSHOOT))
                {
                    return (false, widget_flags);
                }
                self.brush_config.new_style_seeds();
                self.brush.start(element, now, &self.brush_config);
            }
            Tool::Eraser => {
                widget_flags |=
                    self.eraser
                        .erase_to(element.pos, &self.eraser_config, &mut self.store);
            }
        }
        widget_flags.redraw = true;
        (true, widget_flags)
    }

    /// The pen moved while touching the surface.
    pub fn pen_move(&mut self, element: Element, now: Instant) -> WidgetFlags {
        let event = PenEvent::Down {
            element,
            modifier_keys: HashSet::new(),
        };
        self.pen_continue(event, element, now)
    }

    /// The pen was lifted.
    pub fn pen_up(&mut self, element: Element, now: Instant) -> WidgetFlags {
        let event = PenEvent::Up {
            element,
            modifier_keys: HashSet::new(),
        };
        let widget_flags = self.pen_continue(event, element, now);
        widget_flags | self.pen_finish(now)
    }

    fn pen_continue(&mut self, event: PenEvent, element: Element, now: Instant) -> WidgetFlags {
        let mut widget_flags = WidgetFlags::default();
        if self.eraser.is_erasing() {
            widget_flags |= self
                .eraser
                .erase_to(element.pos, &self.eraser_config, &mut self.store);
        } else if self.brush.is_drawing() {
            widget_flags.redraw = true;
            if let Some((stroke, layer)) = self.brush.handle_event(event, now) {
                self.store
                    .insert_stroke(Stroke::BrushStroke(stroke), Some(layer));
                widget_flags |= self.commit(now);
            }
        }
        widget_flags
    }

    /// End the current action and keep its result.
    pub fn pen_finish(&mut self, now: Instant) -> WidgetFlags {
        if self.eraser.is_erasing() {
            self.eraser.finish();
            return self.commit(now);
        }
        self.pen_continue(PenEvent::Cancel, Element::default(), now)
    }

    /// End the current action and drop an unfinished stroke, for example because a second finger
    /// turned the touch into a gesture. What was already erased stays erased.
    pub fn pen_discard(&mut self) {
        self.brush.discard();
        if self.eraser.is_erasing() {
            self.eraser.finish();
            let _ = self.store.record(Instant::default());
        }
    }

    /// Final ink that was not drawn yet. See [Brush::take_new_ink].
    pub fn take_new_ink(&mut self) -> Scene {
        self.brush.take_new_ink()
    }

    /// The changing end of the live stroke. See [Brush::tail].
    pub fn live_tail(&self) -> Scene {
        self.brush.tail(self.camera.total_zoom())
    }

    pub fn live_is_below_ink(&self) -> bool {
        self.brush.live_is_below_ink()
    }

    pub fn live_opacity(&self) -> f64 {
        self.brush.live_opacity()
    }

    // Document

    /// Finish a modification: fit the document and add a history entry.
    fn commit(&mut self, now: Instant) -> WidgetFlags {
        let mut widget_flags =
            self.document.resize_autoexpand(&self.store, &self.camera) | self.store.record(now);
        widget_flags.redraw = true;
        widget_flags.store_modified = true;
        widget_flags
    }

    pub fn can_undo(&self) -> bool {
        self.store.can_undo()
    }

    pub fn can_redo(&self) -> bool {
        self.store.can_redo()
    }

    /// Undo the last change. Does nothing while the pen is down.
    pub fn undo(&mut self, now: Instant) -> WidgetFlags {
        if self.pen_is_down() {
            return WidgetFlags::default();
        }
        self.store.undo(now) | self.document.resize_autoexpand(&self.store, &self.camera)
    }

    /// Redo the last undone change. Does nothing while the pen is down.
    pub fn redo(&mut self, now: Instant) -> WidgetFlags {
        if self.pen_is_down() {
            return WidgetFlags::default();
        }
        self.store.redo(now) | self.document.resize_autoexpand(&self.store, &self.camera)
    }

    /// Change format, background and layout. Values outside of the allowed range are corrected.
    pub fn set_document_config(&mut self, mut config: DocumentConfig) -> WidgetFlags {
        const PATTERN_SIZE_MIN: f64 = 1.0;
        let format = &mut config.format;
        let (width, height, dpi) = (format.width(), format.height(), format.dpi());
        format.set_width(width);
        format.set_height(height);
        format.set_dpi(dpi);
        config.background.pattern_size = config
            .background
            .pattern_size
            .map(|v| v.clamp(PATTERN_SIZE_MIN, Format::WIDTH_MAX));

        config.background.pattern_width = config
            .background
            .pattern_width
            .clamp(Background::PATTERN_WIDTH_MIN, Background::PATTERN_WIDTH_MAX);

        let old = std::mem::replace(&mut self.document.config, config);
        let mut widget_flags =
            if old.layout != config.layout || old.format.size() != config.format.size() {
                self.document
                    .resize_to_fit_content(&self.store, &self.camera)
            } else {
                WidgetFlags::default()
            };
        widget_flags |= self.camera.set_offset(self.camera.offset(), &self.document);
        widget_flags.redraw = true;
        widget_flags.store_modified = true;
        widget_flags
    }

    /// Change the brush. Does not affect a stroke that is being drawn.
    pub fn set_brush_config(&mut self, mut config: BrushConfig) {
        config.sanitize();
        self.brush_config = config;
    }

    pub fn set_eraser_config(&mut self, mut config: EraserConfig) {
        config.width = config
            .width
            .clamp(EraserConfig::WIDTH_MIN, EraserConfig::WIDTH_MAX);
        self.eraser_config = config;
    }

    pub fn set_layout(&mut self, layout: Layout) -> WidgetFlags {
        if self.document.config.layout == layout {
            return self.document.resize_autoexpand(&self.store, &self.camera);
        }
        self.document.config.layout = layout;
        self.document
            .resize_to_fit_content(&self.store, &self.camera)
            | self.camera.set_offset(self.camera.offset(), &self.document)
    }

    // View

    pub fn set_view_size(&mut self, size: na::Vector2<f64>, scale_factor: f64) -> WidgetFlags {
        self.camera.set_size(size)
            | self.camera.set_scale_factor(scale_factor)
            | self.document.expand_autoexpand(&self.camera, &self.store)
            | self.camera.set_offset(self.camera.offset(), &self.document)
    }

    /// Move the view. Growing layouts grow with it.
    pub fn set_view_offset(&mut self, offset: na::Vector2<f64>) -> WidgetFlags {
        self.camera.set_offset(offset, &self.document)
            | self.document.expand_autoexpand(&self.camera, &self.store)
    }

    /// Change the zoom so that the given point of the surface stays where it is.
    pub fn zoom_around(&mut self, zoom: f64, surface_pos: na::Vector2<f64>) -> WidgetFlags {
        let doc_pos = (self.camera.offset() + surface_pos) / self.camera.total_zoom();
        let widget_flags = self.camera.zoom_to(zoom);
        widget_flags | self.set_view_offset(doc_pos * self.camera.total_zoom() - surface_pos)
    }

    /// What has to be redrawn since the last call.
    pub fn take_render_changes(&mut self) -> RenderChanges {
        self.store.take_render_changes()
    }
}
