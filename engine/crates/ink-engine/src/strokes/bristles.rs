//! The Heavy Oil Bristles brush, ported from the v1 web app.
//!
//! Upstream has no such brush. Strokes are stored in its textured style plus an extra field, so
//! desktop Rnote can open them but draws its own dots.
//!
//! Everything is a function of the distance from the start of the stroke. Ink that is already on the
//! page therefore never changes while the stroke gets longer.

// Imports
use ink_compose::scene::Scene;
use ink_compose::style::Composer;
use ink_compose::style::PressureCurve;
use ink_compose::style::smooth::SmoothOptions;
use ink_compose::style::textured::TexturedOptions;
use ink_compose::{Color, PenPath, penpath::Segment};
use kurbo::BezPath;
use piet::RenderContext;
use serde::{Deserialize, Serialize};

/// How a stroke in the textured style is drawn.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename = "brush_texture")]
pub enum BrushTexture {
    /// The dots of upstream. Files without this information contain such strokes.
    #[default]
    #[serde(rename = "dots")]
    Dots,
    #[serde(rename = "bristles")]
    Bristles,
}

impl BrushTexture {
    pub(crate) fn is_dots(&self) -> bool {
        *self == Self::Dots
    }
}

const RIBBONS: u32 = 14;
/// Live ink is settled in pieces of at least this many samples. The ribbons are translucent, so
/// every join between two pieces is a little visible until the stroke is finished.
const MIN_SETTLED_SAMPLES: f64 = 48.0;
/// Opacity and relative width of the ribbons in the centre, in between, and at the edge.
const TIERS: [(f64, f64); 3] = [(0.95, 1.62), (0.86, 1.38), (0.78, 1.15)];

type Vec2 = na::Vector2<f64>;

#[derive(Clone, Copy)]
struct Sample {
    pos: Vec2,
    normal: Vec2,
    width: f64,
}

/// The path with positions looked up by distance from the start.
struct Track {
    samples: Vec<Sample>,
    step: f64,
    total: f64,
}

impl Track {
    fn new(path: &PenPath, width: f64, curve: PressureCurve, step: f64) -> Option<Self> {
        let points = flatten(path, width, curve);
        let mut distances = vec![0.0];
        for pair in points.windows(2) {
            distances.push(distances[distances.len() - 1] + (pair[1].0 - pair[0].0).norm());
        }
        let total = *distances.last()?;
        // Also rejects positions that are not finite
        if !(total > 1e-6 && total.is_finite()) {
            return None;
        }

        let mut at = 1;
        let mut positions = Vec::new();
        let count = (total / step).ceil() as usize;
        for i in 0..=count {
            // The last sample continues the line beyond the end, which keeps the spacing even
            let s = i as f64 * step;
            while at + 1 < points.len() && distances[at] < s {
                at += 1;
            }
            let length = distances[at] - distances[at - 1];
            let t = if length > 0.0 {
                (s - distances[at - 1]) / length
            } else {
                0.0
            };
            let (a, b) = (points[at - 1], points[at]);
            let t = t.min(1.0 + step / length.max(step));
            positions.push((a.0 + (b.0 - a.0) * t, a.1 + (b.1 - a.1) * t.min(1.0)));
        }

        let samples = (0..positions.len())
            .map(|i| {
                let before = positions[i.saturating_sub(1)].0;
                let after = positions[(i + 1).min(positions.len() - 1)].0;
                let direction = (after - before).try_normalize(1e-9).unwrap_or_else(Vec2::x);
                Sample {
                    pos: positions[i].0,
                    normal: na::vector![-direction[1], direction[0]],
                    width: positions[i].1.max(0.1),
                }
            })
            .collect();
        Some(Self {
            samples,
            step,
            total,
        })
    }

    fn at(&self, s: f64) -> Sample {
        let last = self.samples.len() - 1;
        let i = ((s / self.step) as usize).min(last);
        let (a, b) = (self.samples[i], self.samples[(i + 1).min(last)]);
        let t = (s / self.step - i as f64).clamp(0.0, 1.0);
        Sample {
            pos: a.pos.lerp(&b.pos, t),
            normal: a.normal.lerp(&b.normal, t),
            width: a.width + (b.width - a.width) * t,
        }
    }
}

/// Points and widths along the path, with curves as short lines.
fn flatten(path: &PenPath, width: f64, curve: PressureCurve) -> Vec<(Vec2, f64)> {
    let width_at = |pressure: f64| curve.apply(width, pressure.clamp(0.0, 1.0));
    let mut out = vec![(path.start.pos, width_at(path.start.pressure))];
    for segment in &path.segments {
        let (p0, w0) = out[out.len() - 1];
        let end = segment.end();
        let w1 = width_at(end.pressure);
        let (cp1, cp2) = match segment {
            Segment::LineTo { .. } => {
                out.push((end.pos, w1));
                continue;
            }
            // The cubic curve that equals the quadratic one
            Segment::QuadBezTo { cp, .. } => (p0.lerp(cp, 2.0 / 3.0), end.pos.lerp(cp, 2.0 / 3.0)),
            Segment::CubBezTo { cp1, cp2, .. } => (*cp1, *cp2),
        };
        let hull = (cp1 - p0).norm() + (cp2 - cp1).norm() + (end.pos - cp2).norm();
        let n = (hull / 4.0).ceil().clamp(2.0, 64.0) as usize;
        for i in 1..=n {
            let t = i as f64 / n as f64;
            let u = 1.0 - t;
            let pos = p0 * (u * u * u)
                + cp1 * (3.0 * u * u * t)
                + cp2 * (3.0 * u * t * t)
                + end.pos * (t * t * t);
            out.push((pos, w0 + (w1 - w0) * t));
        }
    }
    out
}

/// A reproducible number from 0 to 1.
fn hash01(seed: u32, i: i64) -> f64 {
    let mut h = seed ^ (i as u32).wrapping_add(1).wrapping_mul(0x9e37_79b9);
    h = (h ^ (h >> 16)).wrapping_mul(0x85eb_ca6b);
    h = (h ^ (h >> 13)).wrapping_mul(0xc2b2_ae35);
    f64::from(h ^ (h >> 16)) / 4_294_967_296.0
}

/// Smooth noise from -1 to 1.
fn noise(seed: u32, t: f64) -> f64 {
    let cell = t.floor();
    let f = t - cell;
    let (a, b) = (hash01(seed, cell as i64), hash01(seed, cell as i64 + 1));
    (a + (b - a) * f * f * (3.0 - 2.0 * f)) * 2.0 - 1.0
}

/// The distance between samples along the stroke.
fn step_for(width: f64) -> f64 {
    (width * 0.2).max(1.8)
}

/// Draw the whole path with bristles.
pub fn draw(path: &PenPath, options: &TexturedOptions, scene: &mut Scene) {
    draw_from(path, options, 0.0, scene);
}

/// Draw the path from the given distance to its end.
pub fn draw_from(path: &PenPath, options: &TexturedOptions, from: f64, scene: &mut Scene) {
    let width = options.stroke_width;
    match Track::new(path, width, options.pressure_curve, step_for(width)) {
        Some(track) => draw_ribbons(&track, options, from, f64::INFINITY, scene),
        None => {
            // A tap leaves a dot
            let mut dot = SmoothOptions::default();
            dot.stroke_width = width;
            dot.stroke_color = options.stroke_color;
            dot.pressure_curve = options.pressure_curve;
            PenPath::new(path.start).draw_composed(scene, &dot);
        }
    }
}

/// Draw the part after the given distance that stays the same however the path continues.
///
/// Returns the distance up to which the stroke is drawn now.
pub fn draw_settled(
    path: &PenPath,
    options: &TexturedOptions,
    from: f64,
    scene: &mut Scene,
) -> f64 {
    let width = options.stroke_width;
    let step = step_for(width);
    let Some(track) = Track::new(path, width, options.pressure_curve, step) else {
        return from;
    };
    // The rounding of the start depends on the length of short strokes
    if track.total < width * 1.1 {
        return from;
    }
    // Leave out the rounded end, and samples whose direction depends on the next one
    let to = ((track.total - width * 0.5 - 2.0) / step - 2.0).floor() * step;
    if to - from < MIN_SETTLED_SAMPLES * step {
        return from;
    }
    draw_ribbons(&track, options, from, to, scene);
    to
}

fn draw_ribbons(track: &Track, options: &TexturedOptions, from: f64, to: f64, scene: &mut Scene) {
    let Some(color) = options.stroke_color else {
        return;
    };
    let (width, step) = (options.stroke_width, track.step);
    let seed = options.seed.unwrap_or(0) as u32;
    let mut paths = [BezPath::new(), BezPath::new(), BezPath::new()];

    for ribbon in 0..RIBBONS {
        let seed = seed.wrapping_add(ribbon * 1013);
        let spread = 2.0 * f64::from(ribbon) / f64::from(RIBBONS - 1) - 1.0;
        let jitter = (hash01(seed, 17) * 2.0 - 1.0) * 0.4 / f64::from(RIBBONS);
        // Position across the stroke, from -1 to 1
        let u = (spread + jitter).clamp(-1.0, 1.0);
        let tier = match u.abs() {
            x if x < 0.35 => 0,
            x if x < 0.7 => 1,
            _ => 2,
        };
        let edge = tier == 2;
        let wobble = if edge { 0.26 } else { 0.2 };

        // Ribbons at the edge start later and end earlier, which rounds both ends
        let inset = (1.0 - (1.0 - u * u).max(0.0).sqrt()) * (width * 0.5).min(track.total / 2.2);
        let (start, end) = (inset, track.total - inset);
        let (first, last) = (start.max(from), end.min(to));
        if first >= last {
            continue;
        }
        let point = |s: f64| {
            let sample = track.at(s);
            let across = u + noise(seed, s / (width * 0.9).max(4.0)) * wobble;
            let p = sample.pos + sample.normal * (across * sample.width * 0.5);
            kurbo::Point::new(p[0], p[1])
        };
        // Gaps where the brush runs dry at its edge
        let is_gap = |s: f64| {
            edge && s > start + 2.0
                && s < end - 2.0
                && hash01(seed, (s / (width * 0.6)).floor() as i64) < 0.12
        };

        let out = &mut paths[tier];
        let mut drawing = !is_gap(first);
        if drawing {
            out.move_to(point(first));
        }
        let index = (first / step).floor() as usize + 1;
        for s in (index..).map(|i| i as f64 * step).take_while(|&s| s < last) {
            if is_gap(s) {
                drawing = false;
            } else if drawing {
                out.line_to(point(s));
            } else {
                out.move_to(point(s));
                drawing = true;
            }
        }
        if drawing && !is_gap(last) {
            out.line_to(point(last));
        }
    }

    // Round ends of two pieces would overlap and show as dark spots
    let whole = from <= 0.0 && to >= track.total;
    let cap = if whole {
        piet::LineCap::Round
    } else {
        piet::LineCap::Butt
    };
    let style = piet::StrokeStyle::new()
        .line_cap(cap)
        .line_join(piet::LineJoin::Round);
    for (tier, (alpha, relative_width)) in TIERS.into_iter().enumerate().rev() {
        let color = Color {
            a: color.a * alpha,
            ..color
        };
        let minimum = 0.65 - 0.1 * tier as f64;
        let line_width = (width / f64::from(RIBBONS) * relative_width).max(minimum);
        scene.stroke_styled(&paths[tier], &piet::Color::from(color), line_width, &style);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use ink_compose::penpath::Element;
    use ink_compose::scene::DrawCmd;
    use kurbo::PathEl;
    use std::collections::HashSet;

    fn wave(n: usize) -> PenPath {
        PenPath::try_from_elements((0..n).map(|i| {
            let x = i as f64 * 7.0;
            Element::new(
                na::vector![x, 30.0 * (x / 50.0).sin()],
                0.3 + 0.004 * i as f64,
            )
        }))
        .unwrap()
    }

    fn points(path: &PenPath) -> Vec<(f64, f64)> {
        let mut options = TexturedOptions::default();
        options.seed = Some(u64::MAX - 5);
        options.stroke_width = 12.0;
        let mut scene = Scene::new();
        draw(path, &options, &mut scene);
        assert_eq!(scene.cmds().len(), 3);
        let mut out = vec![];
        for cmd in scene.cmds() {
            let DrawCmd::Stroke { path, .. } = cmd else {
                panic!("expected a stroke");
            };
            out.extend(path.elements().iter().map(|el| match el {
                PathEl::MoveTo(p) | PathEl::LineTo(p) => (p.x, p.y),
                _ => panic!("expected lines"),
            }));
        }
        out
    }

    #[test]
    fn existing_ink_does_not_move_when_the_stroke_gets_longer() {
        let bits = |(x, y): &(f64, f64)| (x.to_bits(), y.to_bits());
        let long: HashSet<_> = points(&wave(80)).iter().map(bits).collect();
        for n in [20, 33, 50] {
            let end = (n - 1) as f64 * 7.0;
            let short = points(&wave(n));
            let settled: Vec<_> = short.iter().filter(|p| p.0 < end - 25.0).collect();
            assert!(settled.len() > 200);
            assert!(settled.iter().all(|p| long.contains(&bits(p))), "{n}");
        }
    }

    #[test]
    fn ink_stays_inside_of_the_bounds_used_for_redrawing() {
        use p2d::bounding_volume::BoundingVolume;
        let path = wave(60);
        let mut options = TexturedOptions::default();
        options.stroke_width = 12.0;
        let bounds = path.composed_bounds(&options).tightened(1.0);
        for (x, y) in points(&path) {
            assert!(bounds.contains_local_point(&na::point![x, y]));
        }
    }

    #[test]
    fn taps_and_broken_paths_do_not_fail() {
        let mut scene = Scene::new();
        let dot = PenPath::new(Element::new(na::vector![5.0, 5.0], 0.5));
        draw(&dot, &TexturedOptions::default(), &mut scene);
        assert!(!scene.is_empty());
        let mut broken = wave(3);
        broken.start.pos[0] = f64::NAN;
        draw(&broken, &TexturedOptions::default(), &mut scene);
        broken.start.pos[0] = f64::INFINITY;
        draw(&broken, &TexturedOptions::default(), &mut scene);
    }
    #[test]
    fn drawing_in_pieces_covers_the_same_points_as_drawing_at_once() {
        let mut options = TexturedOptions::default();
        options.seed = Some(u64::MAX - 5);
        options.stroke_width = 12.0;
        let mut scene = Scene::new();
        let mut inked = 0.0;
        for n in 2..=80 {
            let next = draw_settled(&wave(n), &options, inked, &mut scene);
            assert!(next >= inked);
            inked = next;
        }
        assert!(inked > 400.0);
        draw_from(&wave(80), &options, inked, &mut scene);

        let bits = |(x, y): &(f64, f64)| (x.to_bits(), y.to_bits());
        let mut pieces = HashSet::new();
        for cmd in scene.cmds() {
            if let DrawCmd::Stroke { path, .. } = cmd {
                pieces.extend(path.elements().iter().filter_map(|el| match el {
                    PathEl::MoveTo(p) | PathEl::LineTo(p) => Some(bits(&(p.x, p.y))),
                    _ => None,
                }));
            }
        }
        let whole: HashSet<_> = points(&wave(80)).iter().map(bits).collect();
        assert_eq!(pieces, whole);
    }
}
