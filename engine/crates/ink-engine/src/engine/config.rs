// Imports
use serde::{Deserialize, Serialize};

/// Settings that belong to the app, not to a document.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default, rename = "engine_config")]
pub struct EngineConfig {
    #[serde(rename = "snap_positions")]
    pub snap_positions: bool,
}
