//! Export of documents, single pages and selections.

// Imports
use crate::background;
use anyhow::Context;
use ink_compose::SplitOrder;
use ink_compose::scene::{DrawCmd, Scene};
use ink_compose::shapes::{Rectangle, Shapeable};
use ink_engine::Engine;
use ink_engine::engine::StrokeContent;
use ink_engine::strokes::Stroke;
use ink_export::{
    Bitmap, ExportReport, Item, JpegOptions, Page, PdfOptions, PngOptions, SvgImage, SvgOptions,
};
use kurbo::Affine;
use p2d::bounding_volume::{Aabb, BoundingVolume};
use serde::Deserialize;

/// Pixels per document unit for everything that has to become a bitmap.
pub const BITMAP_SCALE: f64 = 1.8;
const BITMAP_SCALE_RANGE: std::ops::RangeInclusive<f64> = 0.1..=10.0;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum DocFormat {
    Svg,
    Pdf,
    Xopp,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum PageFormat {
    Svg,
    Png,
    Jpeg,
}

/// What is drawn besides the strokes.
#[derive(Debug, Clone, Copy, Deserialize)]
pub struct Look {
    #[serde(rename = "with_background")]
    pub background: bool,
    #[serde(rename = "with_pattern")]
    pub pattern: bool,
    pub optimize_printing: bool,
}

impl Look {
    pub const STROKES_ONLY: Self = Self {
        background: false,
        pattern: false,
        optimize_printing: false,
    };
}

/// Settings, with the field names desktop Rnote uses.
#[derive(Debug, Clone, Copy, Deserialize)]
pub struct DocPrefs {
    #[serde(flatten)]
    pub look: Look,
    pub export_format: DocFormat,
    pub page_order: SplitOrder,
}

#[derive(Debug, Clone, Copy, Deserialize)]
pub struct PagePrefs {
    #[serde(flatten)]
    pub look: Look,
    pub export_format: PageFormat,
    pub bitmap_scalefactor: f64,
    pub jpg_quality: u8,
    /// Added around a selection.
    #[serde(default)]
    pub margin: f64,
}

/// One exported file and what is missing in it, in plain words.
#[derive(Debug, Clone, Default)]
pub struct Exported {
    pub bytes: Vec<u8>,
    pub problems: Vec<String>,
}

/// Export the whole document as one file.
pub fn document(engine: &Engine, title: &str, prefs: &DocPrefs) -> anyhow::Result<Exported> {
    match prefs.export_format {
        DocFormat::Xopp => {
            let (bytes, problems) = crate::xopp::export(engine, prefs.page_order)?;
            Ok(Exported { bytes, problems })
        }
        DocFormat::Pdf => {
            let pages = engine
                .pages_with_content(prefs.page_order)
                .into_iter()
                .map(|bounds| to_page(&engine.area_content(bounds), prefs.look, 0.0))
                .collect::<anyhow::Result<Vec<_>>>()?;
            let options = PdfOptions {
                title: Some(title.to_string()),
                fonts: crate::fonts::for_svg(),
                ..Default::default()
            };
            let (bytes, report) = ink_export::export_pdf(&pages, &options)?;
            Ok(Exported {
                bytes,
                problems: problems(&report),
            })
        }
        DocFormat::Svg => {
            let bounds = engine
                .pages_with_content(prefs.page_order)
                .into_iter()
                .fold(Aabb::new_invalid(), |all, page| all.merged(&page));
            let page = to_page(&engine.area_content(bounds), prefs.look, 0.0)?;
            svg(&page)
        }
    }
}

/// Export what is visible in one of [Engine::pages_with_content], or a selection.
pub fn content(content: &StrokeContent, prefs: &PagePrefs) -> anyhow::Result<Exported> {
    let page = to_page(content, prefs.look, prefs.margin.clamp(0.0, 1000.0))?;
    let scale = prefs
        .bitmap_scalefactor
        .clamp(*BITMAP_SCALE_RANGE.start(), *BITMAP_SCALE_RANGE.end());
    let output = match prefs.export_format {
        PageFormat::Svg => return svg(&page),
        PageFormat::Png => ink_export::export_png(
            &page,
            &PngOptions {
                scale,
                fonts: crate::fonts::for_svg(),
                ..Default::default()
            },
        )?,
        PageFormat::Jpeg => ink_export::export_jpeg(
            &page,
            &JpegOptions {
                scale,
                quality: prefs.jpg_quality.clamp(1, 100),
                fonts: crate::fonts::for_svg(),
                ..Default::default()
            },
        )?,
    };
    Ok(Exported {
        bytes: output.bytes,
        problems: problems(&output.report),
    })
}

fn svg(page: &Page) -> anyhow::Result<Exported> {
    let output = ink_export::export_svg(
        page,
        &SvgOptions {
            fonts: crate::fonts::for_svg(),
        },
    )?;
    Ok(Exported {
        bytes: output.svg.into_bytes(),
        problems: problems(&output.report),
    })
}

fn problems(report: &ExportReport) -> Vec<String> {
    let left_out = |issue: &ink_export::ExportIssue| {
        format!("Something on the page was left out ({}).", issue.reason)
    };
    report.issues.iter().map(left_out).collect()
}

/// Convert the content to a page whose upper left corner is the origin.
pub fn to_page(content: &StrokeContent, look: Look, margin: f64) -> anyhow::Result<Page> {
    let bounds = content.bounds().context("there is nothing to export")?;
    let area = bounds.loosened(margin);
    let size = area.extents();
    let mut page = Page::new(size[0], size[1]);
    let to_origin = Affine::translate((-area.mins[0], -area.mins[1]));

    if look.background
        && let Some(background) = &content.background
    {
        let (color, pattern_color) = background::colors(background, look.optimize_printing);
        page.background = Some(piet::Color::from(color).as_rgba_u32());
        if look.pattern {
            let mut scene = Scene::new();
            background::draw_pattern(&mut scene, background, pattern_color, area);
            push_commands(&mut page, scene, to_origin);
        }
    }

    // Ink on an image keeps its color, because the image does not change
    let images: Vec<Aabb> = content
        .strokes
        .iter()
        .filter(|s| matches!(s.as_ref(), Stroke::BitmapImage(_) | Stroke::VectorImage(_)))
        .map(|s| s.bounds())
        .collect();
    for stroke in &content.strokes {
        let mut scene = Scene::new();
        let darkened;
        let mut stroke = stroke.as_ref();
        if look.optimize_printing && !images.iter().any(|i| i.contains(&stroke.bounds())) {
            let mut dark = stroke.clone();
            dark.set_to_darkest_color();
            darkened = dark;
            stroke = &darkened;
        }
        match stroke {
            Stroke::BrushStroke(s) => s.draw(&mut scene),
            Stroke::ShapeStroke(s) => s.draw(&mut scene),
            Stroke::TextStroke(s) => s.draw(&mut scene),
            Stroke::VectorImage(s) => {
                let (half_extents, affine) = placement(&s.rectangle, to_origin);
                page.push(Item::Svg(SvgImage {
                    source: s.svg_data.clone(),
                    intrinsic_size: s.intrinsic_size.into(),
                    half_extents,
                    affine,
                }));
            }
            Stroke::BitmapImage(s) => {
                let (half_extents, affine) = placement(&s.rectangle, to_origin);
                page.push(Item::Bitmap(Bitmap {
                    width: s.image.pixel_width,
                    height: s.image.pixel_height,
                    pixels: s.image.data.to_vec(),
                    half_extents,
                    affine,
                }));
            }
        }
        push_commands(&mut page, scene, to_origin);
    }
    Ok(page)
}

fn placement(rectangle: &Rectangle, to_origin: Affine) -> ([f64; 2], Affine) {
    let m = rectangle.transform.affine.matrix();
    let affine = Affine::new([
        m[(0, 0)],
        m[(1, 0)],
        m[(0, 1)],
        m[(1, 1)],
        m[(0, 2)],
        m[(1, 2)],
    ]);
    (rectangle.cuboid.half_extents.into(), to_origin * affine)
}

fn push_commands(page: &mut Page, scene: Scene, to_origin: Affine) {
    if scene.is_empty() {
        return;
    }
    let mut commands = vec![DrawCmd::Save, DrawCmd::Transform(to_origin)];
    commands.extend(scene.into_cmds());
    commands.push(DrawCmd::Restore);
    page.push(Item::Commands(commands));
}
