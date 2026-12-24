// Imports
use crate::WidgetFlags;
use crate::store::StrokeStore;
use p2d::bounding_volume::Aabb;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename = "eraser_style")]
pub enum EraserStyle {
    #[default]
    #[serde(rename = "trash_colliding_strokes")]
    TrashCollidingStrokes,
    #[serde(rename = "split_colliding_strokes")]
    SplitCollidingStrokes,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default, rename = "eraser_config")]
pub struct EraserConfig {
    #[serde(rename = "width")]
    pub width: f64,
    #[serde(rename = "style")]
    pub style: EraserStyle,
}

impl Default for EraserConfig {
    fn default() -> Self {
        Self {
            width: Self::WIDTH_DEFAULT,
            style: EraserStyle::default(),
        }
    }
}

impl EraserConfig {
    pub const WIDTH_MIN: f64 = 1.0;
    pub const WIDTH_MAX: f64 = 500.0;
    pub const WIDTH_DEFAULT: f64 = 12.0;

    fn bounds(&self, pos: na::Vector2<f64>) -> Aabb {
        Aabb::from_half_extents(pos.into(), na::Vector2::repeat(self.width * 0.5))
    }
}

#[derive(Debug, Default)]
pub struct Eraser {
    last_pos: Option<na::Vector2<f64>>,
}

impl Eraser {
    pub fn is_erasing(&self) -> bool {
        self.last_pos.is_some()
    }

    /// Erase from the last position to the given one.
    ///
    /// Upstream only erases at the reported positions, so a fast movement leaves gaps.
    pub fn erase_to(
        &mut self,
        pos: na::Vector2<f64>,
        config: &EraserConfig,
        store: &mut StrokeStore,
    ) -> WidgetFlags {
        const MAX_STEPS: f64 = 256.0;
        let from = self.last_pos.replace(pos).unwrap_or(pos);
        let steps = ((pos - from).norm() / (config.width * 0.5))
            .ceil()
            .clamp(1.0, MAX_STEPS) as usize;
        let mut widget_flags = WidgetFlags::default();

        for step in 1..=steps {
            let bounds = config.bounds(from.lerp(&pos, step as f64 / steps as f64));
            // Only strokes that are hit matter. The viewport is not needed as a filter.
            widget_flags |= match config.style {
                EraserStyle::TrashCollidingStrokes => store.trash_colliding_strokes(bounds, bounds),
                EraserStyle::SplitCollidingStrokes => {
                    store.split_colliding_strokes(bounds, bounds).1
                }
            };
        }
        widget_flags
    }

    pub fn finish(&mut self) {
        self.last_pos = None;
    }
}
