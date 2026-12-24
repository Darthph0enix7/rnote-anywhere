//! Tools that change the document.

// Modules
pub mod brush;
pub mod brushconfig;
pub mod eraser;

// Re-exports
pub use brush::Brush;
pub use brushconfig::{BrushConfig, BrushStyle};
pub use eraser::{Eraser, EraserConfig, EraserStyle};
