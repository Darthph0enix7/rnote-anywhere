// Imports
use crate::pens::PensConfig;
use serde::{Deserialize, Serialize};

/// Settings that belong to the app, not to a document.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default, rename = "engine_config")]
pub struct EngineConfig {
    #[serde(rename = "pens_config")]
    pub pens_config: PensConfig,
    #[serde(rename = "pen_sounds")]
    pub pen_sounds: bool,
    #[serde(rename = "optimize_epd")]
    pub optimize_epd: bool,
    #[serde(rename = "snap_positions")]
    pub snap_positions: bool,
}
