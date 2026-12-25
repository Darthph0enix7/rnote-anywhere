//! SVG output: one standalone file per page.
//!
//! Vector commands become `<path>` elements in document units, bitmaps become
//! embedded PNGs with straight alpha, and SVG images are embedded as nested
//! `<svg>` elements whose ids are made unique so two images cannot clash.
//!
//! An SVG image is written with its own view box and size (both its tree
//! size, so the nested viewport is `(0, 0)..(sw, sh)`), and a `transform` on a
//! wrapper group that maps that rectangle onto the placed rectangle and
//! through the item's affine. A transform on a nested `<svg>` element itself
//! is not applied by all renderers (SVG 1.1 allows it only on `g` etc.), so
//! the transform goes on a `<g>`.

use ink_compose::scene::DrawCmd;
use kurbo::{Affine, BezPath, PathEl};
use piet::{LineCap, LineJoin, StrokeStyle};

use crate::export::{self as shared, ItemOutcome, num};
use crate::ids::Ids;
use crate::{ExportReport, Item, Page, Result, SvgOptions};

/// Builds the standalone SVG file for one page.
pub(crate) fn svg_string(
    page: &Page,
    opts: &SvgOptions,
    report: &mut ExportReport,
) -> Result<String> {
    shared::check_page(page)?;
    let (items, issues) = page.checked_items();
    report.issues.extend(issues);

    let mut out = String::new();
    out.push_str("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    out.push_str(&format!(
        "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" version=\"1.1\" width=\"{w}\" height=\"{h}\" viewBox=\"0 0 {w} {h}\">\n",
        w = num(page.width),
        h = num(page.height),
    ));
    out.push_str(&format!(
        "<defs><clipPath id=\"rn-page\"><rect x=\"0\" y=\"0\" width=\"{}\" height=\"{}\"/></clipPath></defs>\n",
        num(page.width),
        num(page.height)
    ));
    out.push_str("<g clip-path=\"url(#rn-page)\">\n");
    if let Some(bg) = page.background {
        out.push_str(&format!(
            "<rect x=\"0\" y=\"0\" width=\"{}\" height=\"{}\" fill=\"{}\"/>\n",
            num(page.width),
            num(page.height),
            shared::css_rgba(bg)
        ));
    }

    let mut ids = Ids::new();
    let mut bitmaps: std::collections::HashSet<(u32, u32, u64)> = std::collections::HashSet::new();
    for (index, item) in items {
        let outcome = match item {
            Item::Commands(cmds) => match write_commands(&mut out, cmds, &mut ids) {
                Ok(()) => ItemOutcome::Drawn,
                Err(reason) => ItemOutcome::Skipped(reason),
            },
            Item::Bitmap(bitmap) => match shared::png_data_uri(bitmap) {
                Ok(uri) => {
                    // The image is written at its pixel size and the placement
                    // maps that pixel rectangle onto the page. A unit 1x1
                    // image with a rotated matrix is not drawn by Chromium.
                    out.push_str(&format!(
                        "<image x=\"0\" y=\"0\" width=\"{}\" height=\"{}\" preserveAspectRatio=\"none\" transform=\"{}\" xlink:href=\"{uri}\"/>\n",
                        bitmap.width,
                        bitmap.height,
                        shared::matrix(bitmap.placement())
                    ));
                    if bitmaps.insert(shared::bitmap_key(bitmap)) {
                        report.bitmaps_embedded += 1;
                    }
                    ItemOutcome::Drawn
                }
                Err(reason) => ItemOutcome::Skipped(reason),
            },
            Item::Svg(svg) => match crate::svgembed::prepare(svg, &opts.fonts) {
                Ok(prepared) => {
                    let prefix = ids.next("svg");
                    let fragment = crate::svgembed::xml(&prepared, &prefix);
                    // The nested <svg> is in the source's own units: its size
                    // and view box are the tree size, and the wrapper group's
                    // transform maps that rectangle onto the page.
                    let (sw, sh) = prepared.size();
                    out.push_str(&format!(
                        "<g transform=\"{}\"><svg x=\"0\" y=\"0\" width=\"{sw}\" height=\"{sh}\" viewBox=\"0 0 {sw} {sh}\" preserveAspectRatio=\"none\" overflow=\"hidden\">\n{fragment}</svg></g>\n",
                        shared::matrix(svg.placement([sw, sh])),
                    ));
                    report.svg_groups += 1;
                    match prepared.text_issue() {
                        Some(reason) => ItemOutcome::Partial(reason),
                        None => ItemOutcome::Drawn,
                    }
                }
                Err(reason) => ItemOutcome::Skipped(reason),
            },
        };
        shared::apply_outcome(report, index, outcome);
    }

    out.push_str("</g>\n</svg>\n");
    shared::sort_issues(&mut report.issues);
    Ok(out)
}

struct Frame {
    transform: Affine,
    pending: bool,
    /// How many groups this frame has opened and not yet closed.
    open: usize,
}

/// Writes recorded commands as SVG. Each `Save` opens a group that carries
/// the transform and the clips active in that scope; `Restore` closes it. A
/// clip applies only to what follows it, so it starts a fresh group.
///
/// Every command is converted to its markup before it is written, and a
/// command that fails takes the frame stack down to the root with every
/// group closed, so a broken command cannot leave a transform or clip open
/// for the rest of the page.
fn write_commands(
    out: &mut String,
    cmds: &[DrawCmd],
    ids: &mut Ids,
) -> std::result::Result<(), String> {
    let mut frames: Vec<Frame> = vec![Frame {
        transform: Affine::IDENTITY,
        pending: false,
        open: 0,
    }];

    fn flush_transform(out: &mut String, frame: &mut Frame) {
        if frame.pending {
            out.push_str(&format!(
                "<g transform=\"{}\">\n",
                shared::matrix(frame.transform)
            ));
            frame.open += 1;
            frame.pending = false;
        }
    }
    fn close(out: &mut String, frame: &mut Frame) {
        flush_transform(out, frame);
        while frame.open > 0 {
            out.push_str("</g>\n");
            frame.open -= 1;
        }
    }
    fn close_all(out: &mut String, frames: &mut Vec<Frame>) {
        while let Some(mut frame) = frames.pop() {
            close(out, &mut frame);
        }
    }

    for cmd in cmds {
        let Some(top) = frames.last_mut() else {
            break;
        };
        match cmd {
            DrawCmd::Save => {
                flush_transform(out, top);
                frames.push(Frame {
                    transform: Affine::IDENTITY,
                    pending: false,
                    open: 0,
                });
            }
            DrawCmd::Restore => {
                if frames.len() == 1 {
                    // A restore without a save is reported, and nothing is
                    // written for it.
                    close_all(out, &mut frames);
                    return Err("restore without save".to_string());
                }
                let mut top = frames.pop().unwrap_or(Frame {
                    transform: Affine::IDENTITY,
                    pending: false,
                    open: 0,
                });
                close(out, &mut top);
            }
            DrawCmd::Transform(a) => {
                top.transform *= *a;
                top.pending = true;
            }
            DrawCmd::Clip(path) => {
                // An empty clip hides everything that follows, as in the
                // raster and PDF outputs.
                let d = path_data(path).unwrap_or_default();
                flush_transform(out, top);
                let id = ids.next("clip");
                if d.is_empty() {
                    out.push_str(&format!(
                        "<clipPath id=\"{id}\" clipPathUnits=\"userSpaceOnUse\"><path d=\"\" clip-rule=\"nonzero\"/></clipPath>\n<g clip-path=\"url(#{id})\">\n"
                    ));
                } else {
                    out.push_str(&format!(
                        "<clipPath id=\"{id}\" clipPathUnits=\"userSpaceOnUse\"><path d=\"{d}\" clip-rule=\"nonzero\"/></clipPath>\n<g clip-path=\"url(#{id})\">\n"
                    ));
                }
                top.open += 1;
            }
            DrawCmd::Fill {
                path,
                rgba,
                even_odd,
            } => {
                if rgba & 0xff == 0 || path.is_empty() {
                    continue;
                }
                let d = match path_data(path) {
                    Some(d) => d,
                    None => {
                        close_all(out, &mut frames);
                        return Err("fill path has no drawable elements".to_string());
                    }
                };
                flush_transform(out, top);
                let rule = if *even_odd { "evenodd" } else { "nonzero" };
                out.push_str(&format!(
                    "<path d=\"{d}\" fill=\"{}\" fill-rule=\"{rule}\" stroke=\"none\"/>\n",
                    shared::css_rgba(*rgba)
                ));
            }
            DrawCmd::Stroke {
                path,
                rgba,
                width,
                style,
            } => {
                if rgba & 0xff == 0 || path.is_empty() || *width <= 0.0 {
                    continue;
                }
                let d = match path_data(path) {
                    Some(d) => d,
                    None => {
                        close_all(out, &mut frames);
                        return Err("stroke path has no drawable elements".to_string());
                    }
                };
                flush_transform(out, top);
                out.push_str(&format!(
                    "<path d=\"{d}\" fill=\"none\" stroke=\"{}\" stroke-width=\"{}\"{}/>\n",
                    shared::css_rgba(*rgba),
                    num(*width),
                    stroke_attributes(style)
                ));
            }
        }
    }
    close_all(out, &mut frames);
    Ok(())
}

fn stroke_attributes(style: &StrokeStyle) -> String {
    let mut s = String::new();
    s.push_str(" stroke-linecap=\"");
    s.push_str(match style.line_cap {
        LineCap::Butt => "butt",
        LineCap::Round => "round",
        LineCap::Square => "square",
    });
    s.push('"');
    s.push_str(" stroke-linejoin=\"");
    s.push_str(match style.line_join {
        LineJoin::Miter { .. } => "miter",
        LineJoin::Round => "round",
        LineJoin::Bevel => "bevel",
    });
    s.push('"');
    if let LineJoin::Miter { limit } = style.line_join {
        s.push_str(&format!(" stroke-miterlimit=\"{}\"", num(limit)));
    }
    if !style.dash_pattern.is_empty() {
        let list = style
            .dash_pattern
            .iter()
            .map(|v| num(*v))
            .collect::<Vec<_>>()
            .join(" ");
        s.push_str(&format!(" stroke-dasharray=\"{list}\""));
    }
    if style.dash_offset != 0.0 {
        s.push_str(&format!(
            " stroke-dashoffset=\"{}\"",
            num(style.dash_offset)
        ));
    }
    s
}

/// SVG path data in document units. `None` when the path has no drawable
/// element (empty, or only a close).
pub(crate) fn path_data(path: &BezPath) -> Option<String> {
    let mut d = String::new();
    for el in path.elements() {
        match el {
            PathEl::MoveTo(p) => d.push_str(&format!("M {} {}", num(p.x), num(p.y))),
            PathEl::LineTo(p) => d.push_str(&format!("L {} {}", num(p.x), num(p.y))),
            PathEl::QuadTo(a, b) => d.push_str(&format!(
                "Q {} {} {} {}",
                num(a.x),
                num(a.y),
                num(b.x),
                num(b.y)
            )),
            PathEl::CurveTo(a, b, c) => d.push_str(&format!(
                "C {} {} {} {} {} {}",
                num(a.x),
                num(a.y),
                num(b.x),
                num(b.y),
                num(c.x),
                num(c.y)
            )),
            PathEl::ClosePath => d.push('Z'),
        }
        d.push(' ');
    }
    if d.is_empty() { None } else { Some(d) }
}
