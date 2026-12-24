//! Import and export of documents in formats other than `.rnote`.
//!
//! Separate from the engine, so that the browser can load it on demand and run it in a worker.

// Modules
pub mod background;
pub mod export;
pub mod fonts;
pub mod svg;
pub mod xopp;
pub mod xoppformat;

// Renames
extern crate nalgebra as na;
extern crate parry2d_f64 as p2d;

/// A document together with everything that could not be imported, in plain words.
#[derive(Debug)]
pub struct Imported {
    pub snapshot: ink_engine::EngineSnapshot,
    pub problems: Vec<String>,
}
