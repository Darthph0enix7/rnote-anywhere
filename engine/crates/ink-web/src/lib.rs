//! Browser bindings. Only converts types; all behaviour belongs in ink-engine.
//!
//! Settings, which change rarely, are passed as JSON with the field names of the file format.
//! Stroke keys are passed as u64 (BigInt), rectangles as `[min x, min y, max x, max y]` in document
//! coordinates, and pen samples as `[x, y, pressure, time]` in surface pixels and milliseconds.

use ink_compose::penpath::Element;
use ink_compose::scene::Scene;
use ink_compose::time::Instant;
use ink_engine::PenButton;
use ink_engine::store::StrokeKey;
use ink_engine::store::chrono_comp::StrokeLayer;
use ink_engine::strokes::Stroke;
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

fn encode(scene: &Scene) -> Vec<f64> {
    let mut out = Vec::new();
    protocol::encode(scene.cmds(), &mut out);
    out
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

/// Changes since the last call to `take_changes`.
#[wasm_bindgen(getter_with_clone)]
pub struct Changes {
    /// Everything changed. The other fields are empty.
    pub all: bool,
    pub strokes: Vec<u64>,
    /// Rectangles, four numbers each.
    pub damage: Vec<f64>,
}

#[wasm_bindgen]
#[derive(Default)]
pub struct WebEngine {
    inner: Engine,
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

    pub fn text_keys(&self) -> Vec<u64> {
        let keys = self.inner.text_keys();
        keys.iter().map(|k| k.data().as_ffi()).collect()
    }

    /// Only to be used directly after loading.
    pub fn set_text_size(&mut self, stroke: u64, width: f64, height: f64) {
        self.inner
            .set_text_size(key(stroke), vector![width, height]);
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

    /// Returns false if the position is outside of the document.
    pub fn pen_down(&mut self, erase: bool, sample: &[f64]) -> bool {
        if sample.len() < SAMPLE_LEN {
            return false;
        }
        let (element, now) = self.element(sample);
        let button = if erase {
            PenButton::Eraser
        } else {
            PenButton::None
        };
        self.inner.pen_down(button, element, now).0
    }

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

    pub fn pen_discard(&mut self) {
        let _ = self.inner.pen_discard(Instant::default());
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

    /// Drawing commands of a stroke. Empty for text and images, which need platform resources.
    pub fn stroke_commands(&self, stroke: u64) -> Vec<f64> {
        let mut scene = Scene::new();
        match self.inner.store.get_stroke_ref(key(stroke)) {
            Some(Stroke::BrushStroke(s)) => s.draw(&mut scene),
            Some(Stroke::ShapeStroke(s)) => s.draw(&mut scene),
            _ => {}
        }
        encode(&scene)
    }

    /// What a stroke needs to be drawn. Undefined if the stroke does not exist.
    pub fn stroke_kind(&self, stroke: u64) -> Option<StrokeKind> {
        Some(match self.inner.store.get_stroke_ref(key(stroke))? {
            Stroke::BrushStroke(_) | Stroke::ShapeStroke(_) => StrokeKind::Commands,
            Stroke::TextStroke(_) => StrokeKind::Text,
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

    /// The text stroke as JSON.
    pub fn text_data(&self, stroke: u64) -> Result<Option<String>, JsError> {
        match self.inner.store.get_stroke_ref(key(stroke)) {
            Some(Stroke::TextStroke(s)) => to_json(s).map(Some),
            _ => Ok(None),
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
    Text = 1,
    Svg = 2,
    Bitmap = 3,
}
