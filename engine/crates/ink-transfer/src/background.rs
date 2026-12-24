//! The page background as drawing commands. The screen draws its own version, see
//! `web/src/editor/background.ts`, and both have to look the same.

// Imports
use ink_compose::Color;
use ink_compose::scene::Scene;
use ink_engine::document::Background;
use ink_engine::document::background::PatternStyle;
use kurbo::{BezPath, Rect, RoundedRect, Shape};
use p2d::bounding_volume::Aabb;
use piet::RenderContext;

/// More lines and dots than this would only be a grey area in a huge file.
const MAX_MARKS: f64 = 400_000.0;

/// Colors of the background and its pattern. For printing, the paper is white and the pattern of a
/// dark page gets dark.
pub fn colors(background: &Background, optimize_printing: bool) -> (Color, Color) {
    let pattern = background.pattern_color;
    if !optimize_printing {
        (background.color, pattern)
    } else if background.color.luma() > 0.5 {
        (Color::WHITE, pattern)
    } else {
        (Color::WHITE, pattern.to_inverted_brightness_color())
    }
}

/// Multiples of `step` whose mark, reaching `extent` further, can touch the range.
fn multiples(from: f64, to: f64, step: f64, extent: f64) -> impl Iterator<Item = f64> + Clone {
    let first = ((from - extent) / step).floor() as i64;
    (first..)
        .map(move |k| k as f64 * step)
        .take_while(move |v| *v <= to)
}

/// Draw the pattern. Returns false if it is too fine for the area.
pub fn draw_pattern(scene: &mut Scene, background: &Background, color: Color, area: Aabb) -> bool {
    let size = background.pattern_size;
    let factor = background.pattern_width;
    let line = Background::LINE_WIDTH * factor;
    let (x0, y0, x1, y1) = (area.mins[0], area.mins[1], area.maxs[0], area.maxs[1]);
    let iso_width = size[1] * 3_f64.sqrt();
    let (columns, rows) = ((x1 - x0) / size[0], (y1 - y0) / size[1]);
    let marks = match background.pattern {
        PatternStyle::None => return true,
        PatternStyle::Lines => rows,
        PatternStyle::Grid => rows + columns,
        PatternStyle::Dots => rows * columns,
        PatternStyle::IsometricGrid | PatternStyle::IsometricDots => {
            2.0 * rows * (x1 - x0) / iso_width
        }
    };
    // Also false for sizes that are not valid
    if !(marks < MAX_MARKS) || size.iter().any(|v| !(*v > 0.0)) {
        return false;
    }
    let brush = piet::Color::from(color);
    match background.pattern {
        PatternStyle::None => {}
        PatternStyle::Lines | PatternStyle::Grid => {
            for y in multiples(y0, y1, size[1], line) {
                scene.fill(Rect::new(x0, y, x1, y + line), &brush);
            }
            if background.pattern == PatternStyle::Grid {
                for x in multiples(x0, x1, size[0], line) {
                    scene.fill(Rect::new(x, y0, x + line, y1), &brush);
                }
            }
        }
        PatternStyle::Dots => {
            let dot = Background::DOTS_WIDTH * factor;
            let mut path = BezPath::new();
            for y in multiples(y0, y1, size[1], dot) {
                for x in multiples(x0, x1, size[0], dot) {
                    let shape = RoundedRect::new(x, y, x + dot, y + dot, dot / 3.0);
                    path.extend(shape.path_elements(0.01));
                }
            }
            scene.fill(path, &brush);
        }
        PatternStyle::IsometricDots => {
            let h = Background::HEXAGON_HEIGHT * factor;
            let half = 3_f64.sqrt() / 4.0 * h;
            let mut path = BezPath::new();
            let mut hexagon = |x: f64, y: f64| {
                path.move_to((x + half, y + h));
                path.line_to((x + 2.0 * half, y + 0.75 * h));
                path.line_to((x + 2.0 * half, y + 0.25 * h));
                path.line_to((x + half, y));
                path.line_to((x, y + 0.25 * h));
                path.line_to((x, y + 0.75 * h));
                path.close_path();
            };
            for y in multiples(y0, y1, size[1], size[1]) {
                for x in multiples(x0, x1, iso_width, iso_width) {
                    hexagon(x, y);
                    hexagon(x + iso_width * 0.5, y + size[1] * 0.5);
                }
            }
            scene.fill(path, &brush);
        }
        PatternStyle::IsometricGrid => {
            let mut path = BezPath::new();
            let offset = line * 0.5;
            for x in multiples(x0, x1, iso_width * 0.5, line) {
                path.move_to((x + offset, y0));
                path.line_to((x + offset, y1));
            }
            for y in multiples(y0, y1, size[1], size[1]) {
                for x in multiples(x0, x1, iso_width, iso_width) {
                    let x = x + offset;
                    path.move_to((x, y));
                    path.line_to((x + iso_width, y + size[1]));
                    path.move_to((x, y + size[1]));
                    path.line_to((x + iso_width, y));
                }
            }
            scene.stroke(path, &brush, line);
        }
    }
    true
}
