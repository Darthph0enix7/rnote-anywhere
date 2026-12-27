//! Bitmaps and SVGs of a document, to be drawn on any thread.

use crate::convert::*;
use crate::native;
use anyhow::Context;
use ink_engine::image::ImageBytes;
use ink_engine::strokes::Stroke;
use jni::JNIEnv;
use jni::objects::{JByteBuffer, JDoubleArray};
use jni::sys::{jint, jlong};
use resvg::tiny_skia::{PixmapMut, Transform};
use resvg::usvg::Tree;
use std::sync::OnceLock;

pub enum Picture {
    Bitmap(ImageBytes),
    Svg {
        data: String,
        /// Read when it is drawn first. None if it is damaged.
        tree: OnceLock<Option<Tree>>,
    },
}

impl Picture {
    pub fn of(stroke: &Stroke) -> Option<Self> {
        match stroke {
            Stroke::BitmapImage(s) if s.image.is_valid() => {
                Some(Self::Bitmap(s.image.data.clone()))
            }
            Stroke::VectorImage(s) => Some(Self::Svg {
                data: s.svg_data.clone(),
                tree: OnceLock::new(),
            }),
            _ => None,
        }
    }
}

// Pictures are shared between threads
const _: fn() = || {
    fn check<T: Send + Sync>() {}
    check::<Picture>();
};

fn buffer<'a>(env: &JNIEnv, buffer: &JByteBuffer, len: usize) -> anyhow::Result<&'a mut [u8]> {
    anyhow::ensure!(
        env.get_direct_buffer_capacity(buffer)? >= len,
        "the buffer is too small"
    );
    let start = env.get_direct_buffer_address(buffer)?;
    // SAFETY: the memory belongs to the buffer, which Kotlin keeps and does not use during the call.
    Ok(unsafe { std::slice::from_raw_parts_mut(start, len) })
}

native! {
    /// Copy all pixels of a bitmap. Android stores them in the same way as the file format.
    fn pictureCopy(env, picture: jlong, out: JByteBuffer<'l>) {
        let Picture::Bitmap(pixels) = borrow::<Picture>(picture)? else { anyhow::bail!("it is not a bitmap") };
        buffer(env, &out, pixels.len())?.copy_from_slice(pixels);
    }

    /// Draw an SVG into an area of `width` x `height` pixels. `place` is the transform from SVG units
    /// to pixels, a to f.
    fn pictureDraw(env, picture: jlong, place: JDoubleArray<'l>, width: jint, height: jint, out: JByteBuffer<'l>) {
        let Picture::Svg { data, tree } = borrow::<Picture>(picture)? else { anyhow::bail!("it is not an SVG") };
        let tree = tree
            .get_or_init(|| Tree::from_str(data, &ink_transfer::fonts::for_svg().options()).ok())
            .as_ref()
            .context("the SVG can not be read")?;
        let place = doubles(env, &place)?;
        let [a, b, c, d, e, f] = place[..] else { anyhow::bail!("the transform needs six numbers") };
        let place = Transform::from_row(a as f32, b as f32, c as f32, d as f32, e as f32, f as f32);
        let (width, height) = (u32::try_from(width)?, u32::try_from(height)?);
        let pixels = buffer(env, &out, width as usize * height as usize * 4)?;
        pixels.fill(0);
        let mut pixmap = PixmapMut::from_bytes(pixels, width, height).context("the area is empty")?;
        resvg::render(tree, place, &mut pixmap);
    }

    fn pictureFree(env, picture: jlong) {
        drop(take::<Picture>(picture)?);
    }
}
