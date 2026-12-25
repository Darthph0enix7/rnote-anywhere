// Modules
pub mod animation;
pub mod config;
pub mod core;
pub mod snapshot;
pub mod strokecontent;
pub mod view;
pub mod visual_debug;

// Re-exports
pub use animation::Animation;
pub use config::EngineConfig;
pub use core::{Engine, PenButton};
pub use snapshot::EngineSnapshot;
pub use strokecontent::StrokeContent;
pub use view::{EngineView, EngineViewMut};
