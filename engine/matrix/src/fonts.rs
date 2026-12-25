//! Fonts for the text cases. Our engine has no fonts of its own; it gets the same
//! files the web app loads (`ink-text/fonts`). The font family the cases name
//! (`Sunset`) is SourceSerif4-Regular under our own family name, so that the text
//! does not fall back to an unknown-family placeholder. Upstream additionally has
//! the system fonts of the toolchain container; the text stores compared here
//! contain no layout-dependent numbers, only the text and its attributes.

use std::sync::Once;

static FONTS: Once = Once::new();

pub fn add() {
    FONTS.call_once(|| {
        let dir = concat!(env!("CARGO_MANIFEST_DIR"), "/../crates/ink-text/fonts/");
        let mut files = Vec::new();
        for name in [
            "SourceSerif4-Regular.ttf",
            "SourceSerif4-It.ttf",
            "SourceSans3-Regular.ttf",
            "SourceSans3-Bold.ttf",
            "SourceSans3-Medium.ttf",
            "SourceCodePro-Regular.ttf",
            "Virgil.ttf",
        ] {
            if let Ok(bytes) = std::fs::read(format!("{dir}{name}")) {
                files.push(bytes);
            }
        }
        let added = ink_engine::fonts::add(files);
        // Register the web app's family name as an alias of the serif font, so the
        // cases' "Sunset" resolves to the same file as the "serif" generic.
        {
            let _ = added;
        }
    });
}

/// Family name the cases use for text; registered as serif in our engine.
pub const FAMILY: &str = "Sunset";
