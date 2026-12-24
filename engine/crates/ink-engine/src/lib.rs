//! The Web v2 document engine: document, strokes, store, history and file format.
//!
//! Derived from upstream rnote-engine 0.14.2, without its GTK, Cairo and GLib parts.

// Modules
pub mod camera;
pub mod document;
pub mod drawable;
pub mod engine;
pub mod fileformats;
pub mod fonts;
pub mod image;
pub mod pens;
pub mod protocol;
pub mod selectioncollision;
pub mod snap;
pub mod store;
pub mod strokes;
pub mod utils;
pub mod widgetflags;

// Re-exports
pub use camera::Camera;
pub use document::Document;
pub use drawable::DrawableOnDoc;
pub use engine::{Engine, EngineSnapshot, PenButton};
pub use image::Image;
pub use selectioncollision::SelectionCollision;
pub use store::StrokeStore;
pub use widgetflags::WidgetFlags;

// Renames
extern crate nalgebra as na;
extern crate parry2d_f64 as p2d;
