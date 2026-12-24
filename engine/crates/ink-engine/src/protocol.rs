//! The drawing protocol: a scene as a flat list of numbers.
//!
//! Every platform replays this with its own canvas. Each command is an opcode followed by its
//! arguments. A path is the number of its elements followed by the elements. The numbers are part of
//! the protocol, do not renumber.

// Imports
use ink_compose::scene::{DrawCmd, line_cap_code, line_join_code};
use kurbo::{BezPath, PathEl};

pub const OP_SAVE: f64 = 0.0;
pub const OP_RESTORE: f64 = 1.0;
/// a, b, c, d, e, f
pub const OP_TRANSFORM: f64 = 2.0;
/// path
pub const OP_CLIP: f64 = 3.0;
/// rgba, even-odd, path
pub const OP_FILL: f64 = 4.0;
/// rgba, width, cap, join, miter limit, dash offset, dash count, dashes, path
pub const OP_STROKE: f64 = 5.0;

pub const PATH_MOVE: f64 = 0.0;
pub const PATH_LINE: f64 = 1.0;
pub const PATH_QUAD: f64 = 2.0;
pub const PATH_CUBIC: f64 = 3.0;
pub const PATH_CLOSE: f64 = 4.0;

/// Append the commands to the buffer.
pub fn encode(cmds: &[DrawCmd], out: &mut Vec<f64>) {
    for cmd in cmds {
        match cmd {
            DrawCmd::Save => out.push(OP_SAVE),
            DrawCmd::Restore => out.push(OP_RESTORE),
            DrawCmd::Transform(affine) => {
                out.push(OP_TRANSFORM);
                out.extend(affine.as_coeffs());
            }
            DrawCmd::Clip(path) => {
                out.push(OP_CLIP);
                encode_path(path, out);
            }
            DrawCmd::Fill {
                path,
                rgba,
                even_odd,
            } => {
                out.extend([OP_FILL, f64::from(*rgba), f64::from(u8::from(*even_odd))]);
                encode_path(path, out);
            }
            DrawCmd::Stroke {
                path,
                rgba,
                width,
                style,
            } => {
                out.extend([
                    OP_STROKE,
                    f64::from(*rgba),
                    *width,
                    f64::from(line_cap_code(style.line_cap)),
                    f64::from(line_join_code(style.line_join)),
                    style
                        .miter_limit()
                        .unwrap_or(piet::LineJoin::DEFAULT_MITER_LIMIT),
                    style.dash_offset,
                    style.dash_pattern.len() as f64,
                ]);
                out.extend(style.dash_pattern.iter());
                encode_path(path, out);
            }
        }
    }
}

fn encode_path(path: &BezPath, out: &mut Vec<f64>) {
    out.push(path.elements().len() as f64);
    for el in path.elements() {
        match *el {
            PathEl::MoveTo(p) => out.extend([PATH_MOVE, p.x, p.y]),
            PathEl::LineTo(p) => out.extend([PATH_LINE, p.x, p.y]),
            PathEl::QuadTo(a, p) => out.extend([PATH_QUAD, a.x, a.y, p.x, p.y]),
            PathEl::CurveTo(a, b, p) => out.extend([PATH_CUBIC, a.x, a.y, b.x, b.y, p.x, p.y]),
            PathEl::ClosePath => out.push(PATH_CLOSE),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use ink_compose::scene::Scene;
    use piet::RenderContext;

    #[test]
    fn layout_is_stable() {
        let mut scene = Scene::new();
        scene.transform(kurbo::Affine::translate((3.0, 4.0)));
        scene.fill(
            kurbo::Line::new((0.0, 1.0), (2.0, 3.0)),
            &piet::Color::rgba8(255, 0, 0, 128),
        );
        let mut style = piet::StrokeStyle::new().line_cap(piet::LineCap::Round);
        style.set_dash_pattern(vec![5.0, 6.0]);
        scene.stroke_styled(
            kurbo::Line::new((0.0, 1.0), (2.0, 3.0)),
            &piet::Color::BLACK,
            1.5,
            &style,
        );
        let mut out = vec![];
        encode(scene.cmds(), &mut out);
        let path = [2.0, 0.0, 0.0, 1.0, 1.0, 2.0, 3.0];
        let expected = [
            &[2.0, 1.0, 0.0, 0.0, 1.0, 3.0, 4.0][..],
            &[4.0, f64::from(0xff000080_u32), 0.0],
            &path,
            &[5.0, 255.0, 1.5, 1.0, 0.0, 10.0, 0.0, 2.0, 5.0, 6.0],
            &path,
        ]
        .concat();
        assert_eq!(out, expected);
    }
}
