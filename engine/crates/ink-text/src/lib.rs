//! Text layout for the Rnote web engine, independent of browser fonts.
//!
//! The crate lays text out with parley 0.13 (HarfRust shaping, ICU line breaking) using font
//! bytes passed in by the platform, and records glyph outlines into an
//! [`ink_compose::scene::Scene`]. It does not depend on `ink-engine`: the types here are plain
//! data.
//!
//! # Example
//!
//! ```no_run
//! use ink_compose::scene::Scene;
//! use ink_text::{FontDb, RangedAttr, TextAlign, TextAttr, TextStyle, Rgba8};
//!
//! # fn main() -> std::io::Result<()> {
//! let mut db = FontDb::new();
//! db.add_font(std::fs::read("fonts/Virgil.ttf")?);
//! db.add_font(std::fs::read("fonts/SourceSerif4-Regular.ttf")?);
//! db.apply_default_generics();
//!
//! let text = "Hello, world\nSecond line";
//! let style = TextStyle { font_family: "serif".into(), font_size: 24.0, ..Default::default() };
//! let ranged = [RangedAttr { range: 0..5, attr: TextAttr::Underline(true) }];
//!
//! let layout = ink_text::layout(&mut db, text, &style, &ranged, Some(300.0), TextAlign::Start);
//! let (width, height) = layout.size();
//! let caret = layout.hit_test(ink_text::Point { x: 40.0, y: 10.0 });
//! let mut scene = Scene::new();
//! layout.draw(&mut scene);
//! # let _ = (width, height, caret, Rgba8::BLACK);
//! # Ok(())
//! # }
//! ```

#![warn(missing_debug_implementations)]
#![warn(missing_docs)]

pub mod cjk;
pub mod color;
pub mod draw;
pub mod fonts;
pub mod layout;

pub use cjk::{needed_scripts, CjkScript};
pub use color::Rgba8;
pub use draw::DrawCache;
pub use fonts::{AddedFont, FontDb, FontOverride, Generic};
pub use layout::{
    grapheme_boundaries, layout, Caret, LineMetric, Layout, Point, RangedAttr, Rect, TextAlign,
    TextAttr, TextStyle,
};
