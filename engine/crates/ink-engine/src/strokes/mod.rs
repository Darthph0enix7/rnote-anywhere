// Modules
pub mod bitmapimage;
pub mod bristles;
pub mod brushstroke;
pub mod content;
pub mod resize;
pub mod shapestroke;
pub mod stroke;
pub mod textstroke;
pub mod vectorimage;

// Re-exports
pub use bitmapimage::BitmapImage;
pub use bristles::BrushTexture;
pub use brushstroke::BrushStroke;
pub use content::Content;
pub use resize::Resize;
pub use shapestroke::ShapeStroke;
pub use stroke::Stroke;
pub use textstroke::TextStroke;
pub use vectorimage::VectorImage;

// Imports
use ink_compose::Style;
use ink_compose::style::smooth::SmoothOptions;

/// How much the stroke width changes when a stroke is scaled.
///
/// Using the geometric mean behaves the best when scaling non-uniformly.
fn stroke_width_scale(scale: na::Vector2<f64>) -> f64 {
    (scale[0] * scale[1]).abs().sqrt()
}

/// A smooth style with the same width and color.
///
/// Used for combinations without an implementation, rough pen paths and textured shapes. Upstream
/// panics on them, but a file can contain anything.
fn smooth_fallback(style: &Style) -> SmoothOptions {
    let mut options = SmoothOptions::default();
    options.stroke_width = style.stroke_width();
    options.stroke_color = style.stroke_color();
    options.fill_color = style.fill_color();
    options.update_piet_stroke_style();
    options
}
