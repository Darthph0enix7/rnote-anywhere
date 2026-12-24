// Imports
use ink_compose::Color;
use serde::{Deserialize, Serialize};

#[derive(
    Debug,
    Eq,
    PartialEq,
    Clone,
    Copy,
    Serialize,
    Deserialize,
    num_derive::FromPrimitive,
    num_derive::ToPrimitive,
)]
#[serde(rename = "pattern_style")]
pub enum PatternStyle {
    #[serde(rename = "none")]
    None = 0,
    #[serde(rename = "lines")]
    Lines,
    #[serde(rename = "grid")]
    Grid,
    #[serde(rename = "dots")]
    Dots,
    #[serde(rename = "isometric_grid")]
    IsometricGrid,
    #[serde(rename = "isometric_dots")]
    IsometricDots,
}

impl Default for PatternStyle {
    fn default() -> Self {
        Self::Dots
    }
}

impl TryFrom<u32> for PatternStyle {
    type Error = anyhow::Error;

    fn try_from(value: u32) -> Result<Self, Self::Error> {
        num_traits::FromPrimitive::from_u32(value).ok_or_else(|| {
            anyhow::anyhow!("PatternStyle try_from::<u32>() for value {} failed", value)
        })
    }
}

/// 3_f64.sqrt()
const SQRT_THREE: f64 = 1.7320508075688772;

fn calc_width_iso_pattern(spacing: f64) -> f64 {
    spacing * SQRT_THREE
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
#[serde(default, rename = "background")]
pub struct Background {
    #[serde(rename = "color")]
    pub color: Color,
    #[serde(rename = "pattern")]
    pub pattern: PatternStyle,
    #[serde(
        rename = "pattern_size",
        with = "ink_compose::serialize::na_vector2_f64_dp3"
    )]
    pub pattern_size: na::Vector2<f64>,
    #[serde(rename = "pattern_color")]
    pub pattern_color: Color,
    /// Factor for the thickness of lines and dots. Our own addition, which desktop Rnote ignores.
    #[serde(
        rename = "pattern_width",
        skip_serializing_if = "Background::is_default_width"
    )]
    pub pattern_width: f64,
}

impl Default for Background {
    fn default() -> Self {
        Self {
            color: Self::COLOR_DEFAULT,
            pattern: PatternStyle::default(),
            pattern_size: Self::PATTERN_SIZE_DEFAULT,
            pattern_color: Self::PATTERN_COLOR_DEFAULT,
            pattern_width: 1.0,
        }
    }
}

impl Background {
    pub const LINE_WIDTH: f64 = 0.5;
    pub const DOTS_WIDTH: f64 = 1.5;
    pub const HEXAGON_HEIGHT: f64 = 2.0;

    pub const PATTERN_WIDTH_MIN: f64 = 0.25;
    pub const PATTERN_WIDTH_MAX: f64 = 4.0;

    fn is_default_width(width: &f64) -> bool {
        *width == 1.0
    }

    const TILE_MAX_SIZE: f64 = 128.0;
    const COLOR_DEFAULT: Color = Color::WHITE;
    const PATTERN_SIZE_DEFAULT: na::Vector2<f64> = na::vector![32.0, 32.0];
    const PATTERN_COLOR_DEFAULT: Color = Color {
        r: 0.8,
        g: 0.9,
        b: 1.0,
        a: 1.0,
    };

    /// Calculates the tile size as multiple of pattern_size with max size TITLE_MAX_SIZE
    pub fn tile_size(&self) -> na::Vector2<f64> {
        let pattern_size = match self.pattern {
            PatternStyle::None => {
                na::vector![Self::TILE_MAX_SIZE, Self::TILE_MAX_SIZE]
            }
            PatternStyle::Lines => {
                na::vector![Self::TILE_MAX_SIZE, self.pattern_size[1]]
            }
            PatternStyle::IsometricGrid | PatternStyle::IsometricDots => {
                na::vector![
                    calc_width_iso_pattern(self.pattern_size[1]),
                    self.pattern_size[1]
                ]
            }
            _ => self.pattern_size,
        };

        let tile_factor =
            na::Vector2::from_element(Self::TILE_MAX_SIZE).component_div(&pattern_size);

        let tile_width = if tile_factor[0] > 1.0 {
            tile_factor[0].floor() * pattern_size[0]
        } else {
            pattern_size[0]
        };
        let tile_height = if tile_factor[1] > 1.0 {
            tile_factor[1].floor() * pattern_size[1]
        } else {
            pattern_size[1]
        };

        na::vector![tile_width, tile_height]
    }
}
