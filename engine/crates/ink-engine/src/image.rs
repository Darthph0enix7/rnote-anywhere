//! Bitmap image data.

// Imports
use ink_compose::shapes::Rectangle;
use serde::{Deserialize, Serialize};
use std::sync::Arc;

/// Raw pixel bytes.
///
/// Cheap to clone, because history entries and worker copies share them. The bytes are kept exactly
/// as loaded, so that saving writes back what was read.
#[derive(Clone, Default, PartialEq, Eq)]
pub struct ImageBytes(Arc<Vec<u8>>);

impl ImageBytes {
    pub fn new(bytes: Vec<u8>) -> Self {
        Self(Arc::new(bytes))
    }
}

impl std::ops::Deref for ImageBytes {
    type Target = [u8];

    fn deref(&self) -> &Self::Target {
        &self.0
    }
}

impl std::fmt::Debug for ImageBytes {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "ImageBytes({} bytes)", self.0.len())
    }
}

/// (De)serialize [ImageBytes] with base64 encoding
mod image_bytes_base64 {
    use super::ImageBytes;
    use serde::{Deserializer, Serializer};

    pub fn serialize<S: Serializer>(v: &ImageBytes, s: S) -> Result<S::Ok, S::Error> {
        ink_compose::serialize::sliceu8_base64::serialize(&**v, s)
    }

    pub fn deserialize<'de, D: Deserializer<'de>>(d: D) -> Result<ImageBytes, D::Error> {
        ink_compose::serialize::sliceu8_base64::deserialize(d).map(ImageBytes::new)
    }
}

#[non_exhaustive]
#[derive(Debug, Copy, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub enum ImageMemoryFormat {
    #[default]
    R8g8b8a8Premultiplied,
}

/// A bitmap image.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default, rename = "image")]
pub struct Image {
    /// The image data, (de)serialized with base64 encoding.
    #[serde(rename = "data", with = "image_bytes_base64")]
    pub data: ImageBytes,
    /// The target rect in the coordinate space of the document.
    #[serde(rename = "rectangle")]
    pub rect: Rectangle,
    /// Width of the image data.
    #[serde(rename = "pixel_width")]
    pub pixel_width: u32,
    /// Height of the image data.
    #[serde(rename = "pixel_height")]
    pub pixel_height: u32,
    /// Memory format.
    #[serde(rename = "memory_format")]
    pub memory_format: ImageMemoryFormat,
}

impl Image {
    /// Whether the dimensions are positive and match the amount of data.
    pub fn is_valid(&self) -> bool {
        // u64, because the product can exceed 32 bits on WASM
        let expected = 4 * u64::from(self.pixel_width) * u64::from(self.pixel_height);
        expected != 0 && self.data.len() as u64 == expected
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bytes_survive_a_round_trip() {
        let image = Image {
            data: ImageBytes::new((0..16).map(|i| i * 16).collect()),
            pixel_width: 2,
            pixel_height: 2,
            ..Default::default()
        };
        assert!(image.is_valid());
        let json = serde_json::to_string(&image).unwrap();
        let loaded: Image = serde_json::from_str(&json).unwrap();
        assert_eq!(loaded.data, image.data);
    }

    #[test]
    fn wrong_sizes_are_invalid() {
        assert!(!Image::default().is_valid());
        let image = Image {
            data: ImageBytes::new(vec![0; 15]),
            pixel_width: 2,
            pixel_height: 2,
            ..Default::default()
        };
        assert!(!image.is_valid());
    }
}
