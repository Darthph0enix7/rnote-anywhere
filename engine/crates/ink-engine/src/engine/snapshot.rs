// Imports
use crate::fileformats::rnoteformat;
use crate::image::ImageBytes;
use crate::store::{ChronoComponent, StrokeKey};
use crate::strokes::Stroke;
use crate::{Camera, Document};
use serde::{Deserialize, Serialize};
use slotmap::{SecondaryMap, SlotMap};
use std::sync::Arc;

/// Trait for types which hold configuration needed for engine snapshots
pub trait Snapshotable {
    fn extract_snapshot_data(&self) -> Self;
}

// An engine snapshot, used when loading/saving the current document from/into a file.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default, rename = "engine_snapshot")]
pub struct EngineSnapshot {
    #[serde(rename = "document")]
    pub document: Document,
    #[serde(rename = "camera")]
    pub camera: Camera,
    #[serde(rename = "stroke_components")]
    pub stroke_components: Arc<SlotMap<StrokeKey, Arc<Stroke>>>,
    #[serde(rename = "chrono_components")]
    pub chrono_components: Arc<SecondaryMap<StrokeKey, Arc<ChronoComponent>>>,
    #[serde(rename = "chrono_counter")]
    pub chrono_counter: u32,
}

impl Default for EngineSnapshot {
    fn default() -> Self {
        Self {
            document: Document::default(),
            camera: Camera::default(),
            stroke_components: Arc::new(SlotMap::with_key()),
            chrono_components: Arc::new(SecondaryMap::new()),
            chrono_counter: 0,
        }
    }
}

impl EngineSnapshot {
    /// Loads a snapshot from the bytes of a .rnote file.
    pub fn load_from_rnote_bytes(bytes: &[u8]) -> anyhow::Result<Self> {
        rnoteformat::load_snapshot(bytes)
    }

    /// Saves the snapshot as the bytes of a .rnote file.
    pub fn save_as_rnote_bytes(&self) -> anyhow::Result<Vec<u8>> {
        rnoteformat::save_snapshot(self, Vec::new(), rnoteformat::COMPRESSION)
    }

    /// The same content, but faster and larger.
    pub fn save_as_rnote_bytes_fast(&self) -> anyhow::Result<Vec<u8>> {
        rnoteformat::save_snapshot(self, Vec::new(), rnoteformat::COMPRESSION_FAST)
    }

    /// Take the pixels out of all images. Returns None, without a change, if an image is damaged.
    pub fn take_pixels(&mut self) -> Option<Vec<(StrokeKey, ImageBytes)>> {
        let bitmaps: Vec<_> = (self.stroke_components.iter())
            .filter_map(|(key, stroke)| match stroke.as_ref() {
                Stroke::BitmapImage(bitmap) => Some((key, bitmap.image.is_valid())),
                _ => None,
            })
            .collect();
        if bitmaps.iter().any(|(_, valid)| !valid) {
            return None;
        }
        let strokes = Arc::make_mut(&mut self.stroke_components);
        let mut pixels = Vec::new();
        for (key, _) in bitmaps {
            if let Some(Stroke::BitmapImage(bitmap)) = strokes.get_mut(key).map(Arc::make_mut) {
                pixels.push((key, std::mem::take(&mut bitmap.image.data)));
            }
        }
        Some(pixels)
    }

    /// Give an image its pixels back. Returns false if they do not fit.
    pub fn put_pixels(&mut self, key: StrokeKey, pixels: Vec<u8>) -> bool {
        let strokes = Arc::make_mut(&mut self.stroke_components);
        let Some(Stroke::BitmapImage(bitmap)) = strokes.get_mut(key).map(Arc::make_mut) else {
            return false;
        };
        bitmap.image.data = ImageBytes::new(pixels);
        bitmap.image.is_valid()
    }
}
