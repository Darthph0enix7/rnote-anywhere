//! Conversion of Xournal++ documents.

// Imports
use crate::Imported;
use crate::export::Look;
use crate::xoppformat::{
    XoppBackground, XoppBackgroundSolidStyle, XoppBackgroundType, XoppColor, XoppFile, XoppImage,
    XoppLayer, XoppPage, XoppRoot, XoppStroke, XoppText, XoppTool,
};
use anyhow::Context;
use ink_compose::penpath::Element;
use ink_compose::shapes::{Rectangle, Shapeable};
use ink_compose::style::PressureCurve;
use ink_compose::style::smooth::SmoothOptions;
use ink_compose::{Color, PenPath, SplitOrder, Style, Transform};
use ink_engine::Engine;
use ink_engine::document::background::PatternStyle;
use ink_engine::engine::StrokeContent;
use ink_engine::image::{Image, ImageBytes};
use ink_engine::store::chrono_comp::StrokeLayer;
use ink_engine::strokes::textstroke::TextStyle;
use ink_engine::strokes::{BitmapImage, BrushStroke, Stroke, TextStroke};
use p2d::bounding_volume::Aabb;
use std::sync::Arc;

const DPI_MIN: f64 = 1.0;
const DPI_MAX: f64 = 5000.0;

/// Read a `.xopp` file. Its pages are placed below each other.
pub fn import(bytes: &[u8], dpi: f64) -> anyhow::Result<Imported> {
    anyhow::ensure!(
        (DPI_MIN..=DPI_MAX).contains(&dpi),
        "the resolution {dpi} is out of range"
    );
    let root = XoppFile::load_from_bytes(bytes)
        .context("this is not a readable Xournal++ file")?
        .xopp_root;
    let first_page = root.pages.first().context("the file has no pages")?;
    // Files use 72 units per inch
    let scale = dpi / XoppFile::DPI;
    let width = root.pages.iter().map(|p| p.width).fold(0.0, f64::max) * scale;
    let height = root.pages.iter().map(|p| p.height).sum::<f64>() * scale;
    anyhow::ensure!(
        width.is_finite() && height.is_finite() && width > 0.0 && height > 0.0,
        "the pages have no valid size"
    );

    let mut problems = Vec::new();
    let mut engine = Engine::default();
    let document = &mut engine.document;
    document.x = 0.0;
    document.y = 0.0;
    document.width = width;
    document.height = height;
    document.config.format.set_dpi(dpi);
    document.config.format.set_width(width);
    let page_height = height / root.pages.len() as f64;
    document.config.format.set_height(page_height);
    match &first_page.background.bg_type {
        // Their patterns do not match ours, so the background is plain. The same as upstream.
        XoppBackgroundType::Solid { .. } => {
            document.config.background.pattern = PatternStyle::None;
        }
        XoppBackgroundType::Pixmap { .. } | XoppBackgroundType::Pdf => {
            document.config.background.pattern = PatternStyle::None;
            problems.push(
                "The background is a separate file and is missing. Import that file as well."
                    .to_string(),
            );
        }
    }

    let mut offset = na::Vector2::zeros();
    for (i, page) in root.pages.into_iter().enumerate() {
        let mut failed = |what: &str, e: anyhow::Error| {
            problems.push(format!("Page {}: {what} was left out ({e}).", i + 1));
        };
        for layer in page.layers {
            for stroke in layer.strokes {
                match import_stroke(stroke, offset, scale) {
                    Ok((stroke, layer)) => {
                        engine.store.insert_stroke(stroke, Some(layer));
                    }
                    Err(e) => failed("a stroke", e),
                }
            }
            for image in layer.images {
                match import_image(&image, offset, scale) {
                    Ok(image) => {
                        engine.store.insert_stroke(image, None);
                    }
                    Err(e) => failed("an image", e),
                }
            }
            for text in layer.texts {
                engine
                    .store
                    .insert_stroke(import_text(text, offset, scale), None);
            }
        }
        offset[1] += page.height * scale;
    }
    Ok(Imported {
        snapshot: engine.take_snapshot(),
        problems,
    })
}

fn import_color(color: XoppColor) -> Color {
    Color {
        r: f64::from(color.red) / 255.0,
        g: f64::from(color.green) / 255.0,
        b: f64::from(color.blue) / 255.0,
        a: f64::from(color.alpha) / 255.0,
    }
}

fn import_stroke(
    stroke: XoppStroke,
    offset: na::Vector2<f64>,
    scale: f64,
) -> anyhow::Result<(Stroke, StrokeLayer)> {
    let color = import_color(stroke.color);
    let (color, layer) = match stroke.tool {
        XoppTool::Pen => (color, StrokeLayer::UserLayer(0)),
        // Always half transparent in Xournal++
        XoppTool::Highlighter => (Color { a: 0.5, ..color }, StrokeLayer::Highlighter),
        XoppTool::Eraser => (Color::WHITE, StrokeLayer::UserLayer(0)),
    };
    let (&nominal, widths) = stroke.width.split_first().context("it has no width")?;
    // Widths of single points are absolute. Ours are relative to the largest one.
    let largest = widths.iter().copied().fold(0.0, f64::max);
    let (width, pressures) = if largest > 0.0 {
        (largest, widths.iter().map(|w| w / largest).collect())
    } else {
        (nominal, Vec::new())
    };
    anyhow::ensure!(width.is_finite() && width > 0.0, "its width is not valid");
    anyhow::ensure!(
        stroke.coords.iter().flatten().all(|v| v.is_finite()),
        "its position is not valid"
    );
    // One width belongs to each section, so there is one less than there are points
    let last = pressures.last().copied().unwrap_or(1.0);
    let elements = stroke.coords.iter().enumerate().map(|(i, pos)| {
        let pressure = pressures.get(i).copied().unwrap_or(last);
        Element::new(pos * scale + offset, pressure)
    });
    let path = PenPath::try_from_elements(elements).context("it has no points")?;

    let mut options = SmoothOptions::default();
    options.stroke_color = Some(color);
    options.stroke_width = width * scale;
    options.update_piet_stroke_style();
    let stroke = BrushStroke::from_penpath(path, Style::Smooth(options));
    Ok((Stroke::BrushStroke(stroke), layer))
}

fn import_image(image: &XoppImage, offset: na::Vector2<f64>, scale: f64) -> anyhow::Result<Stroke> {
    // Line breaks are allowed inside of the data
    let data: String = image.data.split_whitespace().collect();
    let bytes = base64::Engine::decode(&base64::engine::general_purpose::STANDARD, data)?;
    let mins = na::vector![image.left, image.top] * scale + offset;
    let maxs = na::vector![image.right, image.bottom] * scale + offset;
    let size = maxs - mins;
    anyhow::ensure!(
        size.iter().all(|v| v.is_finite() && *v > 0.0),
        "its size is not valid"
    );
    let rectangle = Rectangle {
        cuboid: p2d::shape::Cuboid::new(size * 0.5),
        transform: Transform::new_w_isometry(na::Isometry2::new((mins + maxs) * 0.5, 0.0)),
    };
    let image = decode_image(&bytes)?;
    Ok(Stroke::BitmapImage(BitmapImage { image, rectangle }))
}

fn import_text(text: XoppText, offset: na::Vector2<f64>, scale: f64) -> Stroke {
    let mut style = TextStyle::default();
    style.color = import_color(text.color);
    style.font_size = (text.size * scale).clamp(TextStyle::FONT_SIZE_MIN, TextStyle::FONT_SIZE_MAX);
    style.font_family = text.font;
    let pos = na::vector![text.x, text.y] * scale + offset;
    Stroke::TextStroke(TextStroke::new(text.text, pos, style))
}

/// Write a `.xopp` file. Everything but brush strokes becomes an image, as in upstream.
///
/// Returns the file and what could not be exported.
pub fn export(engine: &Engine, order: SplitOrder) -> anyhow::Result<(Vec<u8>, Vec<String>)> {
    let config = engine.document.config;
    let scale = XoppFile::DPI / config.format.dpi();
    let mut problems = Vec::new();
    let mut pages = Vec::new();
    for (i, bounds) in engine.pages_with_content(order).into_iter().enumerate() {
        let (mut strokes, mut images) = (Vec::new(), Vec::new());
        for stroke in engine.area_content(bounds).strokes {
            // Neighbouring pages share a border, so a picture that fills a page touches the others
            let is_picture = !matches!(stroke.as_ref(), Stroke::BrushStroke(_));
            if is_picture && !overlaps(stroke.bounds(), bounds) {
                continue;
            }
            if let Stroke::BrushStroke(brushstroke) = stroke.as_ref() {
                strokes.extend(export_stroke(brushstroke, bounds.mins.coords, scale));
                continue;
            }
            match export_image(&stroke, bounds.mins.coords, scale) {
                Ok(image) => images.push(image),
                Err(e) => problems.push(format!("Page {}: an object was left out ({e}).", i + 1)),
            }
        }
        // Images are always below ink in Rnote, so they get a layer of their own
        let layers = vec![
            XoppLayer {
                images,
                ..Default::default()
            },
            XoppLayer {
                strokes,
                ..Default::default()
            },
        ];
        let size = bounds.extents() * scale;
        pages.push(XoppPage {
            width: size[0],
            height: size[1],
            background: XoppBackground {
                name: None,
                bg_type: XoppBackgroundType::Solid {
                    color: export_color(config.background.color),
                    style: XoppBackgroundSolidStyle::Plain,
                },
            },
            layers,
        });
    }
    let title = "Xournal++ document - see https://github.com/xournalpp/xournalpp (exported from Rnote - see https://github.com/flxzt/rnote)";
    let xopp_root = XoppRoot {
        title: title.to_string(),
        fileversion: "4".to_string(),
        preview: String::new(),
        pages,
    };
    Ok((XoppFile { xopp_root }.save_as_bytes()?, problems))
}

fn export_color(color: Color) -> XoppColor {
    let byte = |v: f64| (v.clamp(0.0, 1.0) * 255.0).round() as u8;
    XoppColor {
        red: byte(color.r),
        green: byte(color.g),
        blue: byte(color.b),
        alpha: byte(color.a),
    }
}

fn export_stroke(
    brushstroke: &BrushStroke,
    offset: na::Vector2<f64>,
    scale: f64,
) -> Option<XoppStroke> {
    let style = &brushstroke.style;
    let color = style.stroke_color().filter(|color| color.a > 0.0)?;
    let curve = match style {
        Style::Smooth(options) => options.pressure_curve,
        Style::Textured(options) => options.pressure_curve,
        Style::Rough(_) => PressureCurve::Linear,
    };
    let width = style.stroke_width() * scale;
    let mut elements = brushstroke.path.clone().into_elements();
    // At least two points are needed. A dot becomes a very short line.
    if elements.len() == 1 {
        let mut end = elements[0];
        end.pos[0] += 0.01;
        elements.push(end);
    }
    Some(XoppStroke {
        // Xournal++ only draws highlighter strokes translucent
        tool: if color.a < 1.0 {
            XoppTool::Highlighter
        } else {
            XoppTool::Pen
        },
        color: export_color(color),
        width: std::iter::once(width)
            .chain(elements.iter().map(|e| curve.apply(width, e.pressure)))
            .collect(),
        coords: elements.iter().map(|e| (e.pos - offset) * scale).collect(),
        ..Default::default()
    })
}

/// Whether more than a border is shared.
fn overlaps(a: Aabb, b: Aabb) -> bool {
    const BORDER: f64 = 1.0;
    let shared = a.maxs.coords.inf(&b.maxs.coords) - a.mins.coords.sup(&b.mins.coords);
    // Small things can be thinner than the border
    let needed = (a.extents() * 0.5).inf(&na::Vector2::repeat(BORDER));
    shared[0] >= needed[0] && shared[1] >= needed[1]
}

/// The pixels of an upright bitmap, without scaling them.
fn original_pixels(stroke: &Stroke) -> Option<Vec<u8>> {
    let Stroke::BitmapImage(bitmap) = stroke else {
        return None;
    };
    let m = bitmap.rectangle.transform.affine.matrix();
    let upright = m[(0, 1)].abs() < 1e-9 && m[(1, 0)].abs() < 1e-9;
    if !upright || m[(0, 0)] <= 0.0 || m[(1, 1)] <= 0.0 || !bitmap.image.is_valid() {
        return None;
    }
    encode_image(&bitmap.image)
}

/// Write an image as a PNG file.
fn encode_image(image: &Image) -> Option<Vec<u8>> {
    let mut pixels = image.data.to_vec();
    ink_export::premultiply_to_straight_in_place(&mut pixels);
    let mut out = std::io::Cursor::new(Vec::new());
    image::write_buffer_with_format(
        &mut out,
        &pixels,
        image.pixel_width,
        image.pixel_height,
        image::ColorType::Rgba8,
        image::ImageFormat::Png,
    )
    .ok()?;
    Some(out.into_inner())
}

fn export_image(
    stroke: &Arc<Stroke>,
    offset: na::Vector2<f64>,
    scale: f64,
) -> anyhow::Result<XoppImage> {
    let content = StrokeContent::default().with_strokes(vec![Arc::clone(stroke)]);
    let bounds = content.bounds().context("it is empty")?;
    let png = match original_pixels(stroke) {
        Some(png) => png,
        None => {
            let page = crate::export::to_page(&content, Look::STROKES_ONLY, 0.0)?;
            let png = ink_export::export_png(
                &page,
                &ink_export::PngOptions {
                    scale: crate::export::BITMAP_SCALE,
                    fonts: crate::fonts::for_svg(),
                    ..Default::default()
                },
            )?;
            if let Some(issue) = png.report.issues.first() {
                anyhow::bail!("{}", issue.reason);
            }
            png.bytes
        }
    };
    let (mins, maxs) = (
        (bounds.mins.coords - offset) * scale,
        (bounds.maxs.coords - offset) * scale,
    );
    Ok(XoppImage {
        left: mins[0],
        top: mins[1],
        right: maxs[0],
        bottom: maxs[1],
        data: base64::Engine::encode(&base64::engine::general_purpose::STANDARD, png),
    })
}

/// Decode a PNG or JPEG file.
pub fn decode_image(bytes: &[u8]) -> anyhow::Result<Image> {
    let decoded = image::load_from_memory(bytes)
        .context("the image can not be read")?
        .into_rgba8();
    let (pixel_width, pixel_height) = decoded.dimensions();
    let mut data = decoded.into_raw();
    for pixel in data.chunks_exact_mut(4) {
        let alpha = u16::from(pixel[3]);
        for v in &mut pixel[..3] {
            *v = ((u16::from(*v) * alpha + 127) / 255) as u8;
        }
    }
    Ok(Image {
        data: ImageBytes::new(data),
        rect: Rectangle::from_p2d_aabb(p2d::bounding_volume::Aabb::new(
            na::point![0.0, 0.0],
            na::point![f64::from(pixel_width), f64::from(pixel_height)],
        )),
        pixel_width,
        pixel_height,
        ..Default::default()
    })
}
