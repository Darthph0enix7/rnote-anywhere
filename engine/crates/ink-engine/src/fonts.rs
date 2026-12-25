//! The fonts used for text.
//!
//! Fonts are the same for all documents, so there is one collection. The platform adds the files,
//! because the engine has no access to storage or the network.

// Imports
use ink_text::FontDb;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{LazyLock, Mutex, MutexGuard, PoisonError};

static FONTS: LazyLock<Mutex<FontDb>> = LazyLock::new(|| Mutex::new(FontDb::new()));
/// Changes with every added font, so that layouts made before are recognised as outdated.
static GENERATION: AtomicU64 = AtomicU64::new(0);

pub(crate) fn lock() -> MutexGuard<'static, FontDb> {
    FONTS.lock().unwrap_or_else(PoisonError::into_inner)
}

pub(crate) fn generation() -> u64 {
    GENERATION.load(Ordering::Acquire)
}

/// Add font files. Returns the names of the new font families.
///
/// Engines with an open document need [crate::Engine::fonts_changed] afterwards.
pub fn add(files: impl IntoIterator<Item = Vec<u8>>) -> Vec<String> {
    let mut fonts = lock();
    let before = fonts.family_names();
    for file in files {
        fonts.add_font(file);
    }
    fonts.apply_default_generics();
    GENERATION.fetch_add(1, Ordering::AcqRel);
    let mut names = fonts.family_names();
    names.retain(|name| !before.contains(name));
    names
}

/// The font files for Chinese, Japanese and Korean that the text needs. They are not part of the
/// fonts added at the start, because they are large.
pub fn cjk_files_for(text: &str) -> Vec<&'static str> {
    let scripts = ink_text::needed_scripts(text);
    scripts.into_iter().map(|script| script.file()).collect()
}

pub fn family_names() -> Vec<String> {
    lock().family_names()
}
