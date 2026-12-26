//! The engine that owns one document. Platforms only talk to this type.

// Imports
use crate::document::{Background, DocumentConfig, Format, Layout};
use crate::engine::view::{engine_view, engine_view_mut};
use crate::engine::{Animation, EngineConfig, EngineSnapshot, EngineViewMut, StrokeContent};
use crate::image::ImageBytes;
use crate::pens::{
    Brush, BrushConfig, ClipboardContent, EraserConfig, Pen, PenHolder, PenMode, PenStyle,
    Typewriter,
};
use crate::store::chrono_comp::StrokeLayer;
use crate::store::render_comp::RenderChanges;
use crate::store::{StrokeKey, StrokeStore};
use crate::strokes::Stroke;
use crate::strokes::resize::{Resize, calculate_resize_ratio};
use crate::strokes::textstroke::{TextAlignment, TextAttribute};
use crate::{Camera, Document, DrawableOnDoc, WidgetFlags};
use ink_compose::Color;
use ink_compose::PenEvent;
use ink_compose::SplitOrder;
use ink_compose::eventresult::EventPropagation;
use ink_compose::ext::AabbExt;
use ink_compose::penevent::{KeyboardKey, ModifierKey, ShortcutKey};
use ink_compose::penpath::Element;
use ink_compose::scene::Scene;
use ink_compose::shapes::Shapeable;
use ink_compose::time::Instant;
use p2d::bounding_volume::Aabb;
use std::collections::HashSet;
use std::sync::Arc;

/// Which part or button of the pen is used while it touches.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub enum PenButton {
    #[default]
    None,
    /// The eraser end of the pen.
    Eraser,
    StylusPrimary,
    StylusSecondary,
    MouseSecondary,
}

impl PenButton {
    fn shortcut_key(self) -> Option<ShortcutKey> {
        match self {
            Self::None | Self::Eraser => None,
            Self::StylusPrimary => Some(ShortcutKey::StylusPrimaryButton),
            Self::StylusSecondary => Some(ShortcutKey::StylusSecondaryButton),
            Self::MouseSecondary => Some(ShortcutKey::MouseSecondaryButton),
        }
    }

    fn pen_mode(self) -> PenMode {
        match self {
            Self::Eraser => PenMode::Eraser,
            _ => PenMode::Pen,
        }
    }
}

#[derive(Debug, Default)]
pub struct Engine {
    pub document: Document,
    pub camera: Camera,
    pub store: StrokeStore,
    pub config: EngineConfig,
    /// Inserted pictures are made small enough not to cross a page border.
    pub respect_borders: bool,
    /// The modifier keys that are held at the moment.
    pub modifier_keys: HashSet<ModifierKey>,
    penholder: PenHolder,
    animation: Animation,
    /// The last position while the pen touches the surface.
    touching: Option<Element>,
}

impl Engine {
    // Files

    /// Replace the document with the content of a .rnote file. On failure nothing changes.
    pub fn load_rnote(&mut self, bytes: &[u8]) -> anyhow::Result<WidgetFlags> {
        let snapshot = EngineSnapshot::load_from_rnote_bytes(bytes)?;
        Ok(self.load_snapshot(snapshot))
    }

    pub fn load_snapshot(&mut self, snapshot: EngineSnapshot) -> WidgetFlags {
        let now = Instant::default();
        let _ = self.pen_discard(now);
        // Before the store is replaced, because this can still change the old document
        let _ = self
            .penholder
            .reinstall_pen_current_style(now, &mut engine_view_mut!(self));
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

    /// Adapt all texts to added fonts. Their size can change with the font.
    pub fn fonts_changed(&mut self) -> WidgetFlags {
        for key in self.store.keys_unordered() {
            if matches!(self.store.get_stroke_ref(key), Some(Stroke::TextStroke(_))) {
                let bounds = self.store.get_stroke_ref(key).map(|s| s.bounds());
                if let Some(bounds) = bounds {
                    self.store.update_bounds(key, bounds);
                }
            }
        }
        let mut widget_flags = self.document.resize_autoexpand(&self.store, &self.camera);
        widget_flags.redraw = true;
        widget_flags
    }

    /// The font files for Chinese, Japanese and Korean that the document needs. SVG images only need
    /// them when they are exported.
    pub fn cjk_files(&self, with_images: bool) -> Vec<&'static str> {
        let mut out = Vec::new();
        for key in self.store.keys_unordered() {
            let files = match self.store.get_stroke_ref(key) {
                Some(Stroke::TextStroke(text)) => crate::fonts::cjk_files_for(&text.text),
                Some(Stroke::VectorImage(image)) if with_images => {
                    crate::fonts::cjk_files_for(&image.svg_data)
                }
                _ => continue,
            };
            for file in files {
                if !out.contains(&file) {
                    out.push(file);
                }
            }
        }
        out
    }

    // Pen input, in document coordinates

    /// Whether the pen touches the surface.
    pub fn pen_is_down(&self) -> bool {
        self.touching.is_some()
    }

    fn pen_event(&mut self, event: PenEvent, now: Instant) -> (EventPropagation, WidgetFlags) {
        self.penholder
            .handle_pen_event(event, None, now, &mut engine_view_mut!(self))
    }

    /// The pen touched the surface. Returns false if nothing can be done at this position.
    pub fn pen_down(
        &mut self,
        button: PenButton,
        element: Element,
        now: Instant,
    ) -> (bool, WidgetFlags) {
        // An unfinished stroke means that the platform lost an event. Keep what was drawn.
        let mut widget_flags = self.pen_finish(now);
        widget_flags |=
            self.penholder
                .change_pen_mode(button.pen_mode(), now, &mut engine_view_mut!(self));
        if let Some(key) = button.shortcut_key() {
            widget_flags |= self.pressed_shortcut_key(key, now);
        }
        let event = PenEvent::Down {
            element,
            modifier_keys: self.modifier_keys.clone(),
        };
        let (propagation, flags) = self.pen_event(event, now);
        widget_flags |= flags;
        let accepted = propagation == EventPropagation::Stop;
        if accepted {
            self.touching = Some(element);
        }
        (accepted, widget_flags)
    }

    /// The pen moved while touching the surface.
    pub fn pen_move(&mut self, element: Element, now: Instant) -> WidgetFlags {
        if self.touching.is_none() {
            return WidgetFlags::default();
        }
        self.touching = Some(element);
        let event = PenEvent::Down {
            element,
            modifier_keys: self.modifier_keys.clone(),
        };
        self.pen_event(event, now).1
    }

    /// The pen was lifted.
    pub fn pen_up(&mut self, element: Element, now: Instant) -> WidgetFlags {
        if self.touching.take().is_none() {
            return WidgetFlags::default();
        }
        let event = PenEvent::Up {
            element,
            modifier_keys: self.modifier_keys.clone(),
        };
        self.pen_event(event, now).1
    }

    /// The pen moved above the surface without touching it.
    pub fn pen_hover(&mut self, eraser_end: bool, element: Element, now: Instant) -> WidgetFlags {
        if self.touching.is_some() {
            return WidgetFlags::default();
        }
        let mode = if eraser_end {
            PenMode::Eraser
        } else {
            PenMode::Pen
        };
        let event = PenEvent::Proximity {
            element,
            modifier_keys: self.modifier_keys.clone(),
        };
        self.penholder
            .handle_pen_event(event, Some(mode), now, &mut engine_view_mut!(self))
            .1
    }

    /// The pen left the surface, so nothing should be shown at its last position any more.
    pub fn pen_leave(&mut self, now: Instant) -> WidgetFlags {
        if self.touching.is_none() && matches!(self.penholder.current_pen_ref(), Pen::Eraser(_)) {
            return self.pen_event(PenEvent::Cancel, now).1;
        }
        WidgetFlags::default()
    }

    /// End the current contact and keep its result.
    pub fn pen_finish(&mut self, now: Instant) -> WidgetFlags {
        match self.touching {
            // Without a real end position, the stroke ends with what was drawn
            Some(_) if self.brush().is_some() => {
                self.touching = None;
                self.pen_event(PenEvent::Cancel, now).1
            }
            Some(element) => self.pen_up(element, now),
            None => WidgetFlags::default(),
        }
    }

    /// End the current contact and drop an unfinished stroke, for example because a second finger
    /// turned the touch into a gesture. What was already erased or moved stays that way.
    pub fn pen_discard(&mut self, now: Instant) -> WidgetFlags {
        let Some(element) = self.touching else {
            return WidgetFlags::default();
        };
        match self.penholder.current_pen_mut() {
            Pen::Brush(brush) => {
                brush.discard();
                self.touching = None;
                // Ends a temporary change of the pen as well
                self.pen_event(PenEvent::Cancel, now).1
            }
            Pen::Shaper(_) => {
                self.touching = None;
                self.pen_event(PenEvent::Cancel, now).1
            }
            _ => self.pen_up(element, now),
        }
    }

    /// Returns whether the current pen used the key.
    pub fn key_pressed(&mut self, keyboard_key: KeyboardKey, now: Instant) -> (bool, WidgetFlags) {
        let event = PenEvent::KeyPressed {
            keyboard_key: keyboard_key.filter_convert_unicode_control_chars(),
            modifier_keys: self.modifier_keys.clone(),
        };
        let (propagation, widget_flags) = self.pen_event(event, now);
        (propagation == EventPropagation::Stop, widget_flags)
    }

    /// Text that was typed or came from an input method.
    pub fn text_input(&mut self, text: String, now: Instant) -> WidgetFlags {
        self.pen_event(PenEvent::Text { text }, now).1
    }

    /// Run the action assigned to a button.
    pub fn pressed_shortcut_key(&mut self, key: ShortcutKey, now: Instant) -> WidgetFlags {
        self.penholder
            .handle_pressed_shortcut_key(key, now, &mut engine_view_mut!(self))
            .1
    }

    // Pens

    /// The pen in use, including temporary changes.
    pub fn pen_style(&self) -> PenStyle {
        self.penholder
            .current_pen_style_w_override(&engine_view!(self))
    }

    pub fn change_pen_style(&mut self, style: PenStyle, now: Instant) -> WidgetFlags {
        let mut widget_flags = self.pen_finish(now);
        // Choosing a pen refers to the tip, and ends a temporary change
        widget_flags |=
            self.penholder
                .change_pen_mode(PenMode::Pen, now, &mut engine_view_mut!(self))
                | self
                    .penholder
                    .change_style_override(None, now, &mut engine_view_mut!(self));
        widget_flags
            | self
                .penholder
                .change_style(style, now, &mut engine_view_mut!(self))
    }

    /// Replace all settings. Does not affect a stroke that is being drawn.
    pub fn set_config(&mut self, mut config: EngineConfig, now: Instant) -> WidgetFlags {
        config.pens_config.sanitize();
        let before = self.pen_style();
        self.config = config;
        let mut widget_flags = WidgetFlags::default();
        if self.pen_style() != before {
            self.touching = None;
            widget_flags |= self
                .penholder
                .reinstall_pen_current_style(now, &mut engine_view_mut!(self));
        }
        widget_flags.refresh_ui = true;
        widget_flags.redraw = true;
        widget_flags
    }

    /// What the current pen shows on top of the document. The live stroke of the brush is not
    /// included, see [Self::take_new_ink].
    pub fn pen_overlay(&self) -> Scene {
        let mut scene = Scene::new();
        let view = engine_view!(self);
        // Without this, idle pens would still record empty commands
        if self.penholder.bounds_on_doc(&view).is_none() {
            return scene;
        }
        if let Err(e) = self.penholder.draw_on_doc(&mut scene, &view) {
            tracing::error!("Drawing the pen failed, Err: {e:?}");
        }
        scene
    }

    /// Bounds, hitboxes and positions of everything in the view, for finding problems.
    pub fn debug_overlay(&self) -> Scene {
        let pen_bounds = self.penholder.bounds_on_doc(&engine_view!(self));
        super::visual_debug::draw(self, pen_bounds)
    }

    pub fn debug_statistics(&self) -> super::visual_debug::Statistics {
        super::visual_debug::statistics(self)
    }

    /// Advance animations. Returns whether another frame is needed.
    pub fn animation_frame(&mut self, now: Instant) -> bool {
        if self.animation.process_frame() {
            self.penholder
                .handle_animation_frame(now, &mut engine_view_mut!(self));
        }
        self.animation.frame_in_flight()
    }

    pub fn needs_animation_frame(&self) -> bool {
        self.animation.frame_in_flight()
    }

    fn brush(&self) -> Option<&Brush> {
        match self.penholder.current_pen_ref() {
            Pen::Brush(brush) => Some(brush),
            _ => None,
        }
    }

    /// Final ink that was not drawn yet. See [Brush::take_new_ink].
    pub fn take_new_ink(&mut self) -> Scene {
        match self.penholder.current_pen_mut() {
            Pen::Brush(brush) => brush.take_new_ink(),
            _ => Scene::new(),
        }
    }

    /// The changing end of the live stroke. See [Brush::tail].
    pub fn live_tail(&self) -> Scene {
        let zoom = self.camera.total_zoom();
        self.brush()
            .map_or_else(Scene::new, |brush| brush.tail(zoom))
    }

    pub fn live_is_below_ink(&self) -> bool {
        self.brush().is_some_and(Brush::live_is_below_ink)
    }

    pub fn live_opacity(&self) -> f64 {
        self.brush().map_or(1.0, Brush::live_opacity)
    }

    // Selection

    pub fn selection_keys(&self) -> Vec<StrokeKey> {
        self.store.selection_keys_as_rendered()
    }

    /// Finish a change that was not made with the pen.
    fn finish_change(&mut self, now: Instant) -> WidgetFlags {
        let mut view = engine_view_mut!(self);
        let mut widget_flags =
            self.penholder.current_pen_update_state(&mut view) | view.record_and_resize(now);
        widget_flags.store_modified = true;
        widget_flags
    }

    pub fn select_all(&mut self, now: Instant) -> WidgetFlags {
        let widget_flags = self.change_pen_style(PenStyle::Selector, now);
        let keys = self.store.stroke_keys_as_rendered();
        self.store.set_selected_keys(&keys, true);
        widget_flags | self.finish_change(now)
    }

    pub fn deselect_all(&mut self, now: Instant) -> WidgetFlags {
        let keys = self.selection_keys();
        self.store.set_selected_keys(&keys, false);
        self.finish_change(now)
    }

    pub fn duplicate_selection(&mut self, now: Instant) -> WidgetFlags {
        let keys = self.store.duplicate_selection();
        self.store.update_geometry_for_strokes(&keys);
        self.finish_change(now)
    }

    pub fn trash_selection(&mut self, now: Instant) -> WidgetFlags {
        let keys = self.selection_keys();
        self.store.set_trashed_keys(&keys, true);
        self.finish_change(now)
    }

    pub fn change_selection_stroke_color(&mut self, color: Color, now: Instant) -> WidgetFlags {
        let keys = self.selection_keys();
        self.store.change_stroke_colors(&keys, color) | self.store.record(now)
    }

    pub fn change_selection_fill_color(&mut self, color: Color, now: Instant) -> WidgetFlags {
        let keys = self.selection_keys();
        self.store.change_fill_colors(&keys, color) | self.store.record(now)
    }

    pub fn invert_selection_colors(&mut self, now: Instant) -> WidgetFlags {
        let keys = self.selection_keys();
        self.store.invert_color_brightness(&keys) | self.store.record(now)
    }

    // Export

    /// The areas of all pages that contain something, or the first page of an empty document.
    pub fn pages_with_content(&self, order: SplitOrder) -> Vec<Aabb> {
        const TOLERANCE: f64 = 1e-3;
        let size = self.document.config.format.size();
        let keys = self.store.stroke_keys_as_rendered();
        let strokes = self.store.strokes_bounds(&keys);
        let mut pages = self
            .document
            .bounds()
            .split_extended_origin_aligned(size, order);
        pages.retain(|page| {
            (strokes.iter()).any(|bounds| bounds.intersects_w_tolerance(page, TOLERANCE))
        });
        if pages.is_empty() {
            pages.push(Aabb::new(na::point![0.0, 0.0], size.into()));
        }
        pages
    }

    /// What is visible in the given area, with the background.
    pub fn area_content(&self, bounds: Aabb) -> StrokeContent {
        let keys = self
            .store
            .stroke_keys_as_rendered_intersecting_bounds(bounds);
        StrokeContent::default()
            .with_strokes(self.store.get_strokes_arc(&keys))
            .with_bounds(bounds)
            .with_background(self.document.config.background)
    }

    /// The selected strokes with the background, for exporting them.
    pub fn selection_content(&self) -> Option<StrokeContent> {
        let keys = self.selection_keys();
        (!keys.is_empty()).then(|| {
            StrokeContent::default()
                .with_strokes(self.store.get_strokes_arc(&keys))
                .with_background(self.document.config.background)
        })
    }

    /// The content to copy. None if there is nothing to copy.
    pub fn clipboard_content(&self) -> Option<ClipboardContent> {
        self.penholder.clipboard_content(&engine_view!(self))
    }

    pub fn cut_clipboard_content(
        &mut self,
        now: Instant,
    ) -> (Option<ClipboardContent>, WidgetFlags) {
        self.penholder
            .cut_clipboard_content(now, &mut engine_view_mut!(self))
    }

    /// How much something has to be scaled down to be visible as a whole and fit on the page.
    pub fn fit_ratio(&self, size: na::Vector2<f64>, pos: na::Vector2<f64>) -> f64 {
        let resize = Resize {
            width: self.document.config.format.width(),
            height: self.document.config.format.height(),
            layout_fixed_width: self.document.config.layout.is_fixed_width(),
            max_viewpoint: Some(self.camera.viewport().maxs),
            restrain_to_viewport: true,
            respect_borders: self.respect_borders,
        };
        calculate_resize_ratio(resize, size, pos)
    }

    /// Insert imported pictures as one step. They get selected, unless the document is adjusted to
    /// them.
    pub fn import_strokes(
        &mut self,
        strokes: Vec<(Stroke, Option<StrokeLayer>)>,
        adjust_document: bool,
        now: Instant,
    ) -> WidgetFlags {
        if strokes.is_empty() {
            return WidgetFlags::default();
        }
        let mut widget_flags = self.pen_finish(now);
        let selected = self.selection_keys();
        self.store.set_selected_keys(&selected, false);
        if adjust_document {
            let size = strokes
                .iter()
                .map(|(stroke, _)| stroke.bounds().extents())
                .fold(na::Vector2::zeros(), |all: na::Vector2<f64>, size| {
                    all.sup(&size)
                });
            self.document.config.format.set_width(size[0]);
            self.document.config.format.set_height(size[1]);
            widget_flags |= self.set_layout(Layout::FixedSize);
        } else {
            widget_flags |= self.change_pen_style(PenStyle::Selector, now);
        }
        let inserted: Vec<_> = strokes
            .into_iter()
            .map(|(stroke, layer)| self.store.insert_stroke(stroke, layer))
            .collect();
        widget_flags |= self
            .document
            .resize_to_fit_content(&self.store, &self.camera);
        if !adjust_document {
            self.store.set_selected_keys(&inserted, true);
        }
        widget_flags |= self.finish_change(now);
        widget_flags |= self.camera.set_offset(self.camera.offset(), &self.document);
        widget_flags.refresh_ui = true;
        widget_flags
    }

    /// Insert copied strokes and select them. With `fit`, they are made small enough for the page.
    pub fn insert_stroke_content(
        &mut self,
        content: StrokeContent,
        pos: na::Vector2<f64>,
        fit: bool,
        now: Instant,
    ) -> WidgetFlags {
        let Some(size) = content.size() else {
            return WidgetFlags::default();
        };
        let keys = self.selection_keys();
        self.store.set_selected_keys(&keys, false);
        let widget_flags = self.change_pen_style(PenStyle::Selector, now);
        let ratio = if fit { self.fit_ratio(size, pos) } else { 1.0 };
        let inserted = self.store.insert_stroke_content(content, ratio, pos);
        self.store.update_geometry_for_strokes(&inserted);
        widget_flags | self.finish_change(now)
    }

    // Text

    /// Do something with the text that is being edited, if there is one.
    fn with_typewriter(
        &mut self,
        f: impl FnOnce(&mut Typewriter, &mut EngineViewMut) -> WidgetFlags,
    ) -> WidgetFlags {
        match self.penholder.current_pen_mut() {
            Pen::Typewriter(typewriter) => f(typewriter, &mut engine_view_mut!(self)),
            _ => WidgetFlags::default(),
        }
    }

    /// Whether keys and text are accepted at the moment.
    pub fn accepts_text(&self) -> bool {
        match self.penholder.current_pen_ref() {
            Pen::Typewriter(typewriter) => typewriter.accepts_text(),
            _ => false,
        }
    }

    /// Where the text cursor is on the surface, from top to bottom.
    pub fn text_cursor(&self) -> Option<(na::Point2<f64>, na::Point2<f64>)> {
        let Pen::Typewriter(typewriter) = self.penholder.current_pen_ref() else {
            return None;
        };
        let line = typewriter.cursor_line(&engine_view!(self))?;
        let place = |p: kurbo::Point| {
            self.camera
                .transform()
                .transform_point(&na::point![p.x, p.y])
        };
        Some((place(line.p0), place(line.p1)))
    }

    /// Show or hide the text cursor. To be called regularly while text is accepted.
    pub fn blink_text_cursor(&mut self) {
        if let Pen::Typewriter(typewriter) = self.penholder.current_pen_mut() {
            typewriter.toggle_cursor_visibility();
        }
    }

    /// Insert text at the cursor, or as a new text.
    pub fn insert_text(
        &mut self,
        text: String,
        pos: Option<na::Vector2<f64>>,
        now: Instant,
    ) -> WidgetFlags {
        let widget_flags = self.change_pen_style(PenStyle::Typewriter, now);
        widget_flags | self.with_typewriter(|t, view| t.insert_text(text, pos, now, view))
    }

    /// Format the selected text. Without a selection, the whole text and all new ones.
    pub fn set_text_attribute(&mut self, attribute: TextAttribute, now: Instant) -> WidgetFlags {
        let selected = match self.penholder.current_pen_ref() {
            Pen::Typewriter(typewriter) => typewriter.selection_range().is_some(),
            _ => false,
        };
        if selected {
            return self.with_typewriter(|t, view| {
                t.replace_text_attribute_current_selection(attribute, now, view)
            });
        }
        let style = &mut self.config.pens_config.typewriter_config.text_style;
        style.apply(&attribute);
        self.with_typewriter(|t, view| {
            t.change_text_style_in_modifying_stroke(|style| style.apply(&attribute), now, view)
        })
    }

    /// Add the format to the selected text, or remove it if it is there already.
    pub fn toggle_text_attribute(&mut self, attribute: TextAttribute, now: Instant) -> WidgetFlags {
        self.with_typewriter(|t, view| {
            t.toggle_text_attribute_current_selection(attribute, now, view)
        })
    }

    pub fn remove_text_attributes(&mut self, now: Instant) -> WidgetFlags {
        self.with_typewriter(|t, view| t.remove_text_attributes_current_selection(now, view))
    }

    pub fn set_text_alignment(&mut self, alignment: TextAlignment, now: Instant) -> WidgetFlags {
        let style = &mut self.config.pens_config.typewriter_config.text_style;
        style.alignment = alignment;
        self.with_typewriter(|t, view| {
            t.change_text_style_in_modifying_stroke(|s| s.alignment = alignment, now, view)
        })
    }

    /// Select the word at the cursor, or its line. For double and triple clicks.
    pub fn select_text_at_cursor(&mut self, line: bool) -> WidgetFlags {
        self.with_typewriter(|t, view| {
            if line {
                t.select_closest_line(view);
            } else {
                t.select_closest_word(view);
            }
            let mut widget_flags = WidgetFlags::default();
            widget_flags.redraw = true;
            widget_flags
        })
    }

    // Document

    /// Remove everything from the pages. Can be undone.
    pub fn clear_document(&mut self, now: Instant) -> WidgetFlags {
        let mut widget_flags = self.pen_finish(now);
        let keys = self.store.stroke_keys_as_rendered();
        if !keys.is_empty() {
            self.store.set_selected_keys(&keys, false);
            self.store.set_trashed_keys(&keys, true);
            widget_flags |= self.finish_change(now);
        }
        widget_flags | self.return_to_origin()
    }

    /// Show the upper left corner of the first page.
    pub fn return_to_origin(&mut self) -> WidgetFlags {
        let zoom = self.camera.total_zoom();
        let margin = -Document::SHADOW_WIDTH * zoom;
        let page_width = self.document.config.format.width() * zoom;
        let view_width = self.camera.size()[0];
        let x = if page_width <= view_width {
            (page_width - view_width) * 0.5
        } else {
            margin
        };
        self.set_view_offset(na::vector![x, margin])
    }

    /// Make the document as small as its content allows.
    pub fn resize_to_fit_content(&mut self) -> WidgetFlags {
        let mut widget_flags = self
            .document
            .resize_to_fit_content(&self.store, &self.camera)
            | self.camera.set_offset(self.camera.offset(), &self.document);
        widget_flags.redraw = true;
        widget_flags
    }

    /// Add a page. Only for the layout with a fixed size.
    pub fn add_page(&mut self) -> WidgetFlags {
        let mut widget_flags = WidgetFlags::default();
        if self.document.add_page_fixed_size() {
            widget_flags.resize = true;
            widget_flags.redraw = true;
            widget_flags.store_modified = true;
        }
        widget_flags
    }

    /// Remove the last page with its content. Only for the layout with a fixed size.
    pub fn remove_page(&mut self, now: Instant) -> WidgetFlags {
        let mut widget_flags = WidgetFlags::default();
        if self.document.remove_page_fixed_size() {
            let keys = self
                .store
                .keys_below_y(self.document.y + self.document.height);
            self.store.set_trashed_keys(&keys, true);
            widget_flags |= self
                .penholder
                .current_pen_update_state(&mut engine_view_mut!(self))
                | self.store.record(now)
                | self.camera.set_offset(self.camera.offset(), &self.document);
            widget_flags.resize = true;
            widget_flags.redraw = true;
            widget_flags.store_modified = true;
        }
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
        if let Pen::Typewriter(typewriter) = self.penholder.current_pen_mut() {
            typewriter.prepare_undo(&self.store);
        }
        self.store.undo(now)
            | self.document.resize_autoexpand(&self.store, &self.camera)
            | self
                .penholder
                .current_pen_update_state(&mut engine_view_mut!(self))
    }

    /// Redo the last undone change. Does nothing while the pen is down.
    pub fn redo(&mut self, now: Instant) -> WidgetFlags {
        if self.pen_is_down() {
            return WidgetFlags::default();
        }
        self.store.redo(now)
            | self.document.resize_autoexpand(&self.store, &self.camera)
            | self
                .penholder
                .current_pen_update_state(&mut engine_view_mut!(self))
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
        self.config.pens_config.brush_config = config;
    }

    pub fn set_eraser_config(&mut self, mut config: EraserConfig) {
        config.width = config
            .width
            .clamp(EraserConfig::WIDTH_MIN, EraserConfig::WIDTH_MAX);
        self.config.pens_config.eraser_config = config;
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
