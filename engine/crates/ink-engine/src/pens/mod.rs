//! Tools that react to pen and keyboard events.

// Modules
pub mod brush;
pub mod eraser;
pub mod penbehaviour;
pub mod penholder;
pub mod penmode;
pub mod pensconfig;
pub mod selector;
pub mod shaper;
pub mod shortcuts;
pub mod tools;
pub mod typewriter;

// Re-exports
pub use brush::Brush;
pub use eraser::Eraser;
pub use penbehaviour::{ClipboardContent, PenBehaviour};
pub use penholder::PenHolder;
pub use penmode::PenMode;
pub use pensconfig::PensConfig;
pub use pensconfig::brushconfig::{BrushConfig, BrushStyle};
pub use pensconfig::eraserconfig::{EraserConfig, EraserStyle};
pub use selector::Selector;
pub use shaper::Shaper;
pub use shortcuts::Shortcuts;
pub use tools::Tools;
pub use typewriter::Typewriter;

// Imports
use core::fmt::Display;
use serde::{Deserialize, Serialize};
use std::ops::{Deref, DerefMut};

#[derive(Debug)]
pub enum Pen {
    Brush(Brush),
    Shaper(Shaper),
    Typewriter(Typewriter),
    Eraser(Eraser),
    Selector(Selector),
    Tools(Tools),
}

impl Default for Pen {
    fn default() -> Self {
        Self::Brush(Brush::default())
    }
}

impl From<PenStyle> for Pen {
    fn from(style: PenStyle) -> Self {
        match style {
            PenStyle::Brush => Self::Brush(Brush::default()),
            PenStyle::Shaper => Self::Shaper(Shaper::default()),
            PenStyle::Typewriter => Self::Typewriter(Typewriter::default()),
            PenStyle::Eraser => Self::Eraser(Eraser::default()),
            PenStyle::Selector => Self::Selector(Selector::default()),
            PenStyle::Tools => Self::Tools(Tools::default()),
        }
    }
}

impl Deref for Pen {
    type Target = dyn PenBehaviour;

    fn deref(&self) -> &Self::Target {
        match self {
            Self::Brush(pen) => pen,
            Self::Shaper(pen) => pen,
            Self::Typewriter(pen) => pen,
            Self::Eraser(pen) => pen,
            Self::Selector(pen) => pen,
            Self::Tools(pen) => pen,
        }
    }
}

impl DerefMut for Pen {
    fn deref_mut(&mut self) -> &mut Self::Target {
        match self {
            Self::Brush(pen) => pen,
            Self::Shaper(pen) => pen,
            Self::Typewriter(pen) => pen,
            Self::Eraser(pen) => pen,
            Self::Selector(pen) => pen,
            Self::Tools(pen) => pen,
        }
    }
}

#[derive(
    Eq,
    PartialEq,
    Clone,
    Copy,
    Debug,
    Serialize,
    Deserialize,
    PartialOrd,
    Ord,
    Hash,
    num_derive::FromPrimitive,
    num_derive::ToPrimitive,
)]
#[serde(rename = "pen_style")]
pub enum PenStyle {
    #[serde(rename = "brush")]
    Brush,
    #[serde(rename = "shaper")]
    Shaper,
    #[serde(rename = "typewriter")]
    Typewriter,
    #[serde(rename = "eraser")]
    Eraser,
    #[serde(rename = "selector")]
    Selector,
    #[serde(rename = "tools")]
    Tools,
}

impl Default for PenStyle {
    fn default() -> Self {
        Self::Brush
    }
}

impl TryFrom<u32> for PenStyle {
    type Error = anyhow::Error;

    fn try_from(value: u32) -> Result<Self, Self::Error> {
        num_traits::FromPrimitive::from_u32(value)
            .ok_or_else(|| anyhow::anyhow!("PenStyle try_from::<u32>() for value {} failed", value))
    }
}

impl std::str::FromStr for PenStyle {
    type Err = anyhow::Error;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s {
            "brush" => Ok(Self::Brush),
            "shaper" => Ok(Self::Shaper),
            "typewriter" => Ok(Self::Typewriter),
            "eraser" => Ok(Self::Eraser),
            "selector" => Ok(Self::Selector),
            "tools" => Ok(Self::Tools),
            s => Err(anyhow::anyhow!(
                "Creating PenStyle from &str failed, invalid name {s}"
            )),
        }
    }
}

impl Display for PenStyle {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            PenStyle::Brush => write!(f, "brush"),
            PenStyle::Shaper => write!(f, "shaper"),
            PenStyle::Typewriter => write!(f, "typewriter"),
            PenStyle::Eraser => write!(f, "eraser"),
            PenStyle::Selector => write!(f, "selector"),
            PenStyle::Tools => write!(f, "tools"),
        }
    }
}
