//! Browser bindings. Only converts types; all behaviour belongs in ink-engine.
//!
//! Settings, which change rarely, are passed as JSON with the field names of the file format.
//! Stroke keys are passed as u64 (BigInt), rectangles as `[min x, min y, max x, max y]` in document
//! coordinates, and pen samples as `[x, y, pressure, time]` in surface pixels and milliseconds.

use ink_compose::Color;
use ink_compose::Transform;
use ink_compose::penevent::{KeyboardKey, ModifierKey};
use ink_compose::penpath::Element;
use ink_compose::scene::Scene;
use ink_compose::shapes::Rectangle;
use ink_compose::time::Instant;
use ink_engine::PenButton;
use ink_engine::image::{Image, ImageBytes};
use ink_engine::pens::ClipboardContent;
use ink_engine::store::StrokeKey;
use ink_engine::store::chrono_comp::StrokeLayer;
use ink_engine::strokes::{BitmapImage, Stroke, VectorImage};
use ink_engine::{Engine, EngineSnapshot, WidgetFlags, protocol};
use nalgebra::{point, vector};
use parry2d_f64::bounding_volume::Aabb;
use slotmap::{Key, KeyData};
use wasm_bindgen::prelude::*;

const SAMPLE_LEN: usize = 4;

/// Bits returned by modifying calls.
pub mod flags {
    pub const REDRAW: u32 = 1;
    pub const VIEW: u32 = 2;
    pub const MODIFIED: u32 = 4;
    pub const REFRESH_UI: u32 = 8;
    pub const RESIZE: u32 = 16;
    /// The input was used.
    pub const HANDLED: u32 = 32;
}

fn to_bits(f: WidgetFlags) -> u32 {
    let bit = |set: bool, bit: u32| if set { bit } else { 0 };
    bit(f.redraw, flags::REDRAW)
        | bit(
            f.view_modified || f.zoomed || f.zoomed_temporarily,
            flags::VIEW,
        )
        | bit(f.store_modified, flags::MODIFIED)
        | bit(f.refresh_ui, flags::REFRESH_UI)
        | bit(f.resize, flags::RESIZE)
}

fn handled(value: bool) -> u32 {
    if value { flags::HANDLED } else { 0 }
}

fn encode(scene: &Scene) -> Vec<f64> {
    let mut out = Vec::new();
    protocol::encode(scene.cmds(), &mut out);
    out
}

fn placed(x: f64, y: f64, width: f64, height: f64) -> Rectangle {
    Rectangle {
        cuboid: parry2d_f64::shape::Cuboid::new(vector![width, height] * 0.5),
        transform: Transform::new_w_isometry(nalgebra::Isometry2::new(
            vector![x + width * 0.5, y + height * 0.5],
            0.0,
        )),
    }
}

fn key(raw: u64) -> StrokeKey {
    KeyData::from_ffi(raw).into()
}

fn to_json<T: serde::Serialize>(value: &T) -> Result<String, JsError> {
    Ok(serde_json::to_string(value)?)
}

fn from_json<T: serde::de::DeserializeOwned>(json: &str) -> Result<T, JsError> {
    Ok(serde_json::from_str(json)?)
}

/// Parse a name as used in the settings.
fn from_name<T: serde::de::DeserializeOwned>(name: &str) -> Result<T, JsError> {
    Ok(serde_json::from_value(name.into())?)
}

/// Changes since the last call to `take_changes`.
#[wasm_bindgen(getter_with_clone)]
pub struct Changes {
    /// Everything changed. The other fields are empty.
    pub all: bool,
    pub strokes: Vec<u64>,
    /// Rectangles, four numbers each.
    pub damage: Vec<f64>,
}

/// A document as it is stored, without an engine. For work on files away from the page: loading a
/// file into an engine would adapt the document to the size of the window.
#[wasm_bindgen]
pub struct DocumentFile {
    snapshot: EngineSnapshot,
    pixels: Vec<(StrokeKey, ImageBytes)>,
}

#[wasm_bindgen]
impl DocumentFile {
    #[wasm_bindgen(constructor)]
    pub fn new(bytes: &[u8]) -> Result<Self, JsError> {
        let snapshot = EngineSnapshot::load_from_rnote_bytes(bytes)
            .map_err(|e| JsError::new(&format!("{e:#}")))?;
        Ok(Self {
            snapshot,
            pixels: Vec::new(),
        })
    }

    /// Take the pixels out of the document. Returns the keys of the images, or undefined if one of
    /// them is damaged.
    pub fn take_pixels(&mut self) -> Option<Vec<u64>> {
        self.pixels = self.snapshot.take_pixels()?;
        Some(self.pixels.iter().map(|(k, _)| k.data().as_ffi()).collect())
    }

    /// The pixels of one of the images, in the order of the keys.
    pub fn taken(&self, index: usize) -> Option<Vec<u8>> {
        self.pixels.get(index).map(|(_, pixels)| pixels.to_vec())
    }

    pub fn put_pixels(&mut self, stroke: u64, pixels: Vec<u8>) -> bool {
        self.snapshot.put_pixels(key(stroke), pixels)
    }

    pub fn save(&self) -> Result<Vec<u8>, JsError> {
        self.snapshot
            .save_as_rnote_bytes()
            .map_err(|e| JsError::new(&format!("{e:#}")))
    }
}

#[wasm_bindgen]
#[derive(Default)]
pub struct WebEngine {
    inner: Engine,
    /// Pictures that are inserted with the next call of `import_finish`.
    imports: Vec<(Stroke, Option<StrokeLayer>)>,
}

#[wasm_bindgen]
impl WebEngine {
    #[wasm_bindgen(constructor)]
    pub fn new() -> Self {
        Self::default()
    }

    // Files

    pub fn load(&mut self, bytes: &[u8]) -> Result<u32, JsError> {
        self.inner
            .load_rnote(bytes)
            .map(to_bits)
            .map_err(|e| JsError::new(&format!("{e:#}")))
    }

    pub fn save(&self) -> Result<Vec<u8>, JsError> {
        self.inner
            .take_snapshot()
            .save_as_rnote_bytes()
            .map_err(|e| JsError::new(&format!("{e:#}")))
    }

    /// Replace the document with an empty one.
    pub fn new_document(&mut self) -> u32 {
        to_bits(self.inner.load_snapshot(EngineSnapshot::default()))
    }

    // Import and export. The work is done in a worker, see ink-web-transfer.

    /// The document for the worker. Faster than `save`, but larger.
    pub fn save_for_transfer(&self) -> Result<Vec<u8>, JsError> {
        self.inner
            .take_snapshot()
            .save_as_rnote_bytes_fast()
            .map_err(|e| JsError::new(&format!("{e:#}")))
    }

    pub fn selection_for_export(&self) -> Result<Option<String>, JsError> {
        self.inner
            .selection_content()
            .map(|c| to_json(&c))
            .transpose()
    }

    /// Whether inserted pictures may cross a page border.
    pub fn set_respect_borders(&mut self, on: bool) {
        self.inner.respect_borders = on;
    }

    /// How much a picture has to be scaled down to be visible as a whole.
    pub fn fit_ratio(&self, width: f64, height: f64, x: f64, y: f64) -> f64 {
        self.inner.fit_ratio(vector![width, height], vector![x, y])
    }

    /// Prepare an SVG for `import_finish`. Pages are placed below everything else.
    #[allow(clippy::too_many_arguments)]
    pub fn import_svg(
        &mut self,
        svg_data: String,
        source_width: f64,
        source_height: f64,
        x: f64,
        y: f64,
        width: f64,
        height: f64,
        is_page: bool,
    ) {
        let stroke = Stroke::VectorImage(VectorImage {
            svg_data,
            intrinsic_size: vector![source_width, source_height],
            rectangle: placed(x, y, width, height),
        });
        self.imports
            .push((stroke, is_page.then_some(StrokeLayer::Document)));
    }

    /// Prepare a bitmap for `import_finish`. The pixels are RGBA with premultiplied alpha.
    #[allow(clippy::too_many_arguments)]
    pub fn import_bitmap(
        &mut self,
        pixels: Vec<u8>,
        pixel_width: u32,
        pixel_height: u32,
        x: f64,
        y: f64,
        width: f64,
        height: f64,
        is_page: bool,
    ) {
        let stroke = Stroke::BitmapImage(BitmapImage {
            image: Image {
                data: ImageBytes::new(pixels),
                rect: Rectangle::from_p2d_aabb(Aabb::new(
                    point![0.0, 0.0],
                    point![f64::from(pixel_width), f64::from(pixel_height)],
                )),
                pixel_width,
                pixel_height,
                ..Default::default()
            },
            rectangle: placed(x, y, width, height),
        });
        self.imports
            .push((stroke, is_page.then_some(StrokeLayer::Document)));
    }

    /// Insert the prepared pictures as one step.
    pub fn import_finish(&mut self, adjust_document: bool, now: f64) -> u32 {
        let strokes = std::mem::take(&mut self.imports);
        let now = Instant::from_millis_f64(now);
        to_bits(self.inner.import_strokes(strokes, adjust_document, now))
    }

    pub fn import_cancel(&mut self) {
        self.imports.clear();
    }

    // Crash recovery

    /// The document without the pixels of its images.
    pub fn save_for_recovery(&self) -> Result<Vec<u8>, JsError> {
        self.inner
            .take_recovery_snapshot()
            .save_as_rnote_bytes()
            .map_err(|e| JsError::new(&format!("{e:#}")))
    }

    pub fn bitmap_keys(&self) -> Vec<u64> {
        self.inner
            .bitmap_keys()
            .iter()
            .map(|k| k.data().as_ffi())
            .collect()
    }

    /// Only to be used directly after loading a recovery file.
    pub fn restore_pixels(&mut self, stroke: u64, pixels: Vec<u8>) -> bool {
        self.inner.restore_pixels(key(stroke), pixels)
    }

    // Pen input

    fn element(&self, sample: &[f64]) -> (Element, Instant) {
        let camera = &self.inner.camera;
        let pos = (vector![sample[0], sample[1]] + camera.offset()) / camera.total_zoom();
        (
            Element::new(pos, sample[2]),
            Instant::from_millis_f64(sample[3]),
        )
    }

    /// `button` is 0 for the tip, 1 for the eraser end, 2 and 3 for the side buttons of a pen and 4
    /// for the right mouse button. The result contains HANDLED if something started.
    pub fn pen_down(&mut self, button: u32, sample: &[f64]) -> u32 {
        if sample.len() < SAMPLE_LEN {
            return 0;
        }
        let (element, now) = self.element(sample);
        let button = match button {
            1 => PenButton::Eraser,
            2 => PenButton::StylusPrimary,
            3 => PenButton::StylusSecondary,
            4 => PenButton::MouseSecondary,
            _ => PenButton::None,
        };
        let (accepted, f) = self.inner.pen_down(button, element, now);
        to_bits(f) | handled(accepted)
    }

    /// The pen or mouse moves without touching.
    pub fn pen_hover(&mut self, eraser_end: bool, sample: &[f64]) -> u32 {
        if sample.len() < SAMPLE_LEN {
            return 0;
        }
        let (element, now) = self.element(sample);
        to_bits(self.inner.pen_hover(eraser_end, element, now))
    }

    pub fn pen_leave(&mut self, now: f64) -> u32 {
        to_bits(self.inner.pen_leave(Instant::from_millis_f64(now)))
    }

    /// Bits of the keys that are held: 1 for shift, 2 for ctrl or command, 4 for alt.
    pub fn set_modifiers(&mut self, bits: u32) {
        let keys = [
            ModifierKey::KeyboardShift,
            ModifierKey::KeyboardCtrl,
            ModifierKey::KeyboardAlt,
        ];
        self.inner.modifier_keys = (keys.into_iter().enumerate())
            .filter(|(i, _)| bits & (1 << i) != 0)
            .map(|(_, key)| key)
            .collect();
    }

    /// `name` is a value of `KeyboardEvent.key`. The result contains HANDLED if it was used.
    pub fn key_pressed(&mut self, name: &str, now: f64) -> u32 {
        let mut chars = name.chars();
        let key = match (name, chars.next(), chars.next()) {
            (_, Some(c), None) => KeyboardKey::Unicode(c),
            ("Backspace", ..) => KeyboardKey::BackSpace,
            ("Tab", ..) => KeyboardKey::HorizontalTab,
            ("Enter", ..) => KeyboardKey::CarriageReturn,
            ("Escape", ..) => KeyboardKey::Escape,
            ("Delete", ..) => KeyboardKey::Delete,
            ("ArrowUp", ..) => KeyboardKey::NavUp,
            ("ArrowDown", ..) => KeyboardKey::NavDown,
            ("ArrowLeft", ..) => KeyboardKey::NavLeft,
            ("ArrowRight", ..) => KeyboardKey::NavRight,
            ("Home", ..) => KeyboardKey::Home,
            ("End", ..) => KeyboardKey::End,
            _ => return 0,
        };
        let (used, f) = self.inner.key_pressed(key, Instant::from_millis_f64(now));
        to_bits(f) | handled(used)
    }

    pub fn text_input(&mut self, text: String, now: f64) -> u32 {
        to_bits(self.inner.text_input(text, Instant::from_millis_f64(now)))
    }

    /// Run the action assigned to a button. The names are those of the settings.
    pub fn shortcut_key(&mut self, name: &str, now: f64) -> Result<u32, JsError> {
        let key = from_name(name)?;
        let now = Instant::from_millis_f64(now);
        Ok(to_bits(self.inner.pressed_shortcut_key(key, now)))
    }

    /// The pen in use, including temporary changes. The names are those of the settings.
    pub fn pen_style(&self) -> String {
        self.inner.pen_style().to_string()
    }

    pub fn change_pen_style(&mut self, name: &str, now: f64) -> Result<u32, JsError> {
        let now = Instant::from_millis_f64(now);
        Ok(to_bits(self.inner.change_pen_style(from_name(name)?, now)))
    }

    /// What the pen shows above the document, like handles or a shape that is being drawn.
    pub fn pen_overlay(&self) -> Vec<f64> {
        encode(&self.inner.pen_overlay())
    }

    pub fn debug_overlay(&self) -> Vec<f64> {
        encode(&self.inner.debug_overlay())
    }

    /// Number of strokes: all, in the view, selected, trashed.
    pub fn debug_statistics(&self) -> Vec<u32> {
        let s = self.inner.debug_statistics();
        [s.total, s.in_viewport, s.selected, s.trashed]
            .map(|n| n as u32)
            .to_vec()
    }

    pub fn needs_animation_frame(&self) -> bool {
        self.inner.needs_animation_frame()
    }

    /// Returns whether another frame is needed.
    pub fn animation_frame(&mut self, now: f64) -> bool {
        self.inner.animation_frame(Instant::from_millis_f64(now))
    }

    // Selection

    pub fn selection_len(&self) -> usize {
        self.inner.selection_keys().len()
    }

    pub fn select_all(&mut self, now: f64) -> u32 {
        to_bits(self.inner.select_all(Instant::from_millis_f64(now)))
    }

    pub fn deselect_all(&mut self, now: f64) -> u32 {
        to_bits(self.inner.deselect_all(Instant::from_millis_f64(now)))
    }

    pub fn duplicate_selection(&mut self, now: f64) -> u32 {
        to_bits(
            self.inner
                .duplicate_selection(Instant::from_millis_f64(now)),
        )
    }

    pub fn trash_selection(&mut self, now: f64) -> u32 {
        to_bits(self.inner.trash_selection(Instant::from_millis_f64(now)))
    }

    pub fn invert_selection_colors(&mut self, now: f64) -> u32 {
        to_bits(
            self.inner
                .invert_selection_colors(Instant::from_millis_f64(now)),
        )
    }

    /// Color values from 0 to 1.
    pub fn color_selection(&mut self, fill: bool, r: f64, g: f64, b: f64, a: f64, now: f64) -> u32 {
        let (color, now) = (Color { r, g, b, a }, Instant::from_millis_f64(now));
        to_bits(if fill {
            self.inner.change_selection_fill_color(color, now)
        } else {
            self.inner.change_selection_stroke_color(color, now)
        })
    }

    /// The selected strokes in the format desktop Rnote uses for its clipboard.
    pub fn copy_strokes(&self) -> Result<Option<String>, JsError> {
        match self.inner.clipboard_content() {
            Some(ClipboardContent::Strokes(content)) => to_json(&content).map(Some),
            _ => Ok(None),
        }
    }

    /// Paste strokes and select them. The position is in document coordinates.
    pub fn paste_strokes(
        &mut self,
        json: &str,
        x: f64,
        y: f64,
        fit: bool,
        now: f64,
    ) -> Result<u32, JsError> {
        let now = Instant::from_millis_f64(now);
        let content = from_json(json)?;
        Ok(to_bits(self.inner.insert_stroke_content(
            content,
            vector![x, y],
            fit,
            now,
        )))
    }

    // Text

    /// Add a font file. Returns the names of its font families.
    pub fn add_font(&mut self, bytes: Vec<u8>) -> Vec<String> {
        ink_engine::fonts::add([bytes])
    }

    /// To be called after fonts were added.
    pub fn fonts_changed(&mut self) -> u32 {
        to_bits(self.inner.fonts_changed())
    }

    pub fn font_families(&self) -> Vec<String> {
        ink_engine::fonts::family_names()
    }

    /// Font files for Chinese, Japanese and Korean that the document needs, to be loaded with
    /// `add_font`. SVG images only need them for exports.
    pub fn cjk_files(&self, with_images: bool) -> Vec<String> {
        let files = self.inner.cjk_files(with_images);
        files.into_iter().map(String::from).collect()
    }

    pub fn accepts_text(&self) -> bool {
        self.inner.accepts_text()
    }

    /// Top x, top y, bottom x, bottom y of the text cursor on the surface.
    pub fn text_cursor(&self) -> Option<Vec<f64>> {
        let (top, bottom) = self.inner.text_cursor()?;
        Some(vec![top[0], top[1], bottom[0], bottom[1]])
    }

    pub fn blink_text_cursor(&mut self) {
        self.inner.blink_text_cursor();
    }

    /// Insert text at the cursor, or as a new text in the visible part of the document.
    pub fn insert_text(&mut self, text: String, now: f64) -> u32 {
        to_bits(
            self.inner
                .insert_text(text, None, Instant::from_millis_f64(now)),
        )
    }

    /// Insert a new text at a position in the document.
    pub fn insert_text_at(&mut self, text: String, x: f64, y: f64, now: f64) -> u32 {
        let now = Instant::from_millis_f64(now);
        to_bits(self.inner.insert_text(text, Some(vector![x, y]), now))
    }

    /// `attribute` as in the file format, for example `{"font_size": 20}`.
    pub fn set_text_attribute(&mut self, attribute: &str, now: f64) -> Result<u32, JsError> {
        let now = Instant::from_millis_f64(now);
        Ok(to_bits(
            self.inner.set_text_attribute(from_json(attribute)?, now),
        ))
    }

    pub fn toggle_text_attribute(&mut self, attribute: &str, now: f64) -> Result<u32, JsError> {
        let now = Instant::from_millis_f64(now);
        Ok(to_bits(
            self.inner.toggle_text_attribute(from_json(attribute)?, now),
        ))
    }

    pub fn remove_text_attributes(&mut self, now: f64) -> u32 {
        to_bits(
            self.inner
                .remove_text_attributes(Instant::from_millis_f64(now)),
        )
    }

    /// `start`, `center`, `end` or `fill`.
    pub fn set_text_alignment(&mut self, name: &str, now: f64) -> Result<u32, JsError> {
        let now = Instant::from_millis_f64(now);
        Ok(to_bits(
            self.inner.set_text_alignment(from_name(name)?, now),
        ))
    }

    pub fn select_text_at_cursor(&mut self, line: bool) -> u32 {
        to_bits(self.inner.select_text_at_cursor(line))
    }

    /// The selected text.
    pub fn copy_text(&self) -> Option<String> {
        match self.inner.clipboard_content() {
            Some(ClipboardContent::Text(text)) => Some(text),
            _ => None,
        }
    }

    /// Remove what is selected. To be used after copying it.
    pub fn cut_selection(&mut self, now: f64) -> u32 {
        to_bits(
            self.inner
                .cut_clipboard_content(Instant::from_millis_f64(now))
                .1,
        )
    }

    // Pages

    pub fn clear_document(&mut self, now: f64) -> u32 {
        to_bits(self.inner.clear_document(Instant::from_millis_f64(now)))
    }

    pub fn return_to_origin(&mut self) -> u32 {
        to_bits(self.inner.return_to_origin())
    }

    pub fn resize_to_fit_content(&mut self) -> u32 {
        to_bits(self.inner.resize_to_fit_content())
    }

    pub fn add_page(&mut self) -> u32 {
        to_bits(self.inner.add_page())
    }

    pub fn remove_page(&mut self, now: f64) -> u32 {
        to_bits(self.inner.remove_page(Instant::from_millis_f64(now)))
    }

    // Movement of the pen while it touches

    /// Takes any number of samples, oldest first.
    pub fn pen_move(&mut self, samples: &[f64]) -> u32 {
        samples.chunks_exact(SAMPLE_LEN).fold(0, |bits, sample| {
            let (element, now) = self.element(sample);
            bits | to_bits(self.inner.pen_move(element, now))
        })
    }

    pub fn pen_up(&mut self, sample: &[f64]) -> u32 {
        if sample.len() < SAMPLE_LEN {
            return 0;
        }
        let (element, now) = self.element(sample);
        to_bits(self.inner.pen_up(element, now))
    }

    pub fn pen_finish(&mut self, now: f64) -> u32 {
        to_bits(self.inner.pen_finish(Instant::from_millis_f64(now)))
    }

    pub fn pen_discard(&mut self, now: f64) -> u32 {
        to_bits(self.inner.pen_discard(Instant::from_millis_f64(now)))
    }

    pub fn take_new_ink(&mut self) -> Vec<f64> {
        encode(&self.inner.take_new_ink())
    }

    pub fn live_tail(&self) -> Vec<f64> {
        encode(&self.inner.live_tail())
    }

    pub fn live_is_below_ink(&self) -> bool {
        self.inner.live_is_below_ink()
    }

    pub fn live_opacity(&self) -> f64 {
        self.inner.live_opacity()
    }

    // History

    pub fn undo(&mut self, now: f64) -> u32 {
        to_bits(self.inner.undo(Instant::from_millis_f64(now)))
    }

    pub fn redo(&mut self, now: f64) -> u32 {
        to_bits(self.inner.redo(Instant::from_millis_f64(now)))
    }

    pub fn can_undo(&self) -> bool {
        self.inner.can_undo()
    }

    pub fn can_redo(&self) -> bool {
        self.inner.can_redo()
    }

    // View

    /// Offset x, offset y, zoom
    pub fn view(&self) -> Vec<f64> {
        let camera = &self.inner.camera;
        vec![camera.offset()[0], camera.offset()[1], camera.total_zoom()]
    }

    pub fn set_view_size(&mut self, width: f64, height: f64, scale_factor: f64) -> u32 {
        to_bits(
            self.inner
                .set_view_size(vector![width, height], scale_factor),
        )
    }

    pub fn set_view_offset(&mut self, x: f64, y: f64) -> u32 {
        to_bits(self.inner.set_view_offset(vector![x, y]))
    }

    pub fn zoom_around(&mut self, zoom: f64, x: f64, y: f64) -> u32 {
        to_bits(self.inner.zoom_around(zoom, vector![x, y]))
    }

    pub fn document_bounds(&self) -> Vec<f64> {
        let b = self.inner.document.bounds();
        vec![b.mins[0], b.mins[1], b.maxs[0], b.maxs[1]]
    }

    // Drawing

    pub fn take_changes(&mut self) -> Changes {
        let changes = self.inner.take_render_changes();
        Changes {
            all: changes.all,
            strokes: changes.strokes.iter().map(|k| k.data().as_ffi()).collect(),
            damage: changes
                .damage
                .iter()
                .flat_map(|b| [b.mins[0], b.mins[1], b.maxs[0], b.maxs[1]])
                .collect(),
        }
    }

    /// Strokes touching the rectangle, bottom first.
    pub fn strokes_in(&self, x0: f64, y0: f64, x1: f64, y1: f64) -> Vec<u64> {
        self.inner
            .store
            .stroke_keys_as_rendered_intersecting_bounds(Aabb::new(point![x0, y0], point![x1, y1]))
            .iter()
            .map(|k| k.data().as_ffi())
            .collect()
    }

    /// Drawing commands of a stroke. Empty for images, which need platform resources.
    pub fn stroke_commands(&self, stroke: u64) -> Vec<f64> {
        let mut scene = Scene::new();
        match self.inner.store.get_stroke_ref(key(stroke)) {
            Some(Stroke::BrushStroke(s)) => s.draw(&mut scene),
            Some(Stroke::ShapeStroke(s)) => s.draw(&mut scene),
            Some(Stroke::TextStroke(s)) => s.draw(&mut scene),
            _ => {}
        }
        encode(&scene)
    }

    /// What a stroke needs to be drawn. Undefined if the stroke does not exist.
    pub fn stroke_kind(&self, stroke: u64) -> Option<StrokeKind> {
        Some(match self.inner.store.get_stroke_ref(key(stroke))? {
            Stroke::BrushStroke(_) | Stroke::ShapeStroke(_) | Stroke::TextStroke(_) => {
                StrokeKind::Commands
            }
            Stroke::VectorImage(_) => StrokeKind::Svg,
            Stroke::BitmapImage(_) => StrokeKind::Bitmap,
        })
    }

    /// Whether the stroke belongs below ink, like highlighter strokes and images.
    pub fn is_below_ink(&self, stroke: u64) -> bool {
        !matches!(
            self.inner.store.layer(key(stroke)),
            Some(StrokeLayer::UserLayer(_))
        )
    }

    /// Where an image goes: transform a to f, half width, half height, source width, source height.
    /// The source size is in pixels for bitmaps and in SVG units for vector images.
    pub fn image_placement(&self, stroke: u64) -> Option<Vec<f64>> {
        let (rect, size) = match self.inner.store.get_stroke_ref(key(stroke))? {
            Stroke::BitmapImage(s) => (
                &s.rectangle,
                vector![
                    f64::from(s.image.pixel_width),
                    f64::from(s.image.pixel_height)
                ],
            ),
            Stroke::VectorImage(s) => (&s.rectangle, s.intrinsic_size),
            _ => return None,
        };
        let m = rect.transform.affine.matrix();
        let half = rect.cuboid.half_extents;
        Some(vec![
            m[(0, 0)],
            m[(1, 0)],
            m[(0, 1)],
            m[(1, 1)],
            m[(0, 2)],
            m[(1, 2)],
            half[0],
            half[1],
            size[0],
            size[1],
        ])
    }

    /// The pixels of a bitmap, RGBA with premultiplied alpha. Undefined if the data is damaged.
    pub fn bitmap_pixels(&self, stroke: u64) -> Option<Vec<u8>> {
        match self.inner.store.get_stroke_ref(key(stroke))? {
            Stroke::BitmapImage(s) if s.image.is_valid() => Some(s.image.data.to_vec()),
            _ => None,
        }
    }

    pub fn svg_data(&self, stroke: u64) -> Option<String> {
        match self.inner.store.get_stroke_ref(key(stroke))? {
            Stroke::VectorImage(s) => Some(s.svg_data.clone()),
            _ => None,
        }
    }

    // Settings

    /// Format, background and layout.
    pub fn document_config(&self) -> Result<String, JsError> {
        to_json(&self.inner.document.config)
    }

    pub fn set_document_config(&mut self, json: &str) -> Result<u32, JsError> {
        Ok(to_bits(self.inner.set_document_config(from_json(json)?)))
    }

    /// All settings that belong to the app instead of the document.
    pub fn engine_config(&self) -> Result<String, JsError> {
        to_json(&self.inner.config)
    }

    pub fn set_engine_config(&mut self, json: &str, now: f64) -> Result<u32, JsError> {
        let now = Instant::from_millis_f64(now);
        Ok(to_bits(self.inner.set_config(from_json(json)?, now)))
    }

    pub fn brush_config(&self) -> Result<String, JsError> {
        to_json(&self.inner.config.pens_config.brush_config)
    }

    pub fn set_brush_config(&mut self, json: &str) -> Result<(), JsError> {
        self.inner.set_brush_config(from_json(json)?);
        Ok(())
    }

    pub fn eraser_config(&self) -> Result<String, JsError> {
        to_json(&self.inner.config.pens_config.eraser_config)
    }

    pub fn set_eraser_config(&mut self, json: &str) -> Result<(), JsError> {
        self.inner.set_eraser_config(from_json(json)?);
        Ok(())
    }
}

#[wasm_bindgen]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum StrokeKind {
    Commands = 0,
    Svg = 2,
    Bitmap = 3,
}

/// The same for a text.
#[wasm_bindgen]
pub fn cjk_files_for(text: &str) -> Vec<String> {
    let files = ink_engine::fonts::cjk_files_for(text);
    files.into_iter().map(String::from).collect()
}
