//! Fonts for texts of the document and for texts inside of SVG images.

// Imports
use ink_export::Fonts;
use std::sync::{Mutex, PoisonError};

struct State {
    files: Vec<Vec<u8>>,
    /// Built when it is needed first.
    parsed: Option<Fonts>,
}

static STATE: Mutex<State> = Mutex::new(State {
    files: Vec::new(),
    parsed: None,
});

/// Add a font file.
pub fn add(file: Vec<u8>) {
    let mut state = STATE.lock().unwrap_or_else(PoisonError::into_inner);
    state.files.push(file.clone());
    state.parsed = None;
    ink_engine::fonts::add([file]);
}

pub fn for_svg() -> Fonts {
    let mut state = STATE.lock().unwrap_or_else(PoisonError::into_inner);
    let State { files, parsed } = &mut *state;
    parsed
        .get_or_insert_with(|| Fonts::new(files.iter().cloned()))
        .clone()
}
