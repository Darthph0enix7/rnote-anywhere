//! Browser bindings for import and export. Runs in a worker with its own memory.
//!
//! Errors the user can do something about start with a code and a colon, see
//! `web/src/editor/transfer-client.ts`.

use ink_engine::Engine;
use ink_engine::engine::StrokeContent;
use ink_pdf::{PageLayoutPrefs, PageSpacing, PdfDocument, PdfError};
use ink_transfer::export::{self, DocPrefs, Exported, PagePrefs};
use parry2d_f64::bounding_volume::Aabb;
use serde::Deserialize;
use wasm_bindgen::prelude::*;

fn error(e: anyhow::Error) -> JsError {
    JsError::new(&format!("{e:#}"))
}

fn damaged(e: anyhow::Error) -> JsError {
    JsError::new(&format!("damaged: {e:#}"))
}

fn from_json<T: serde::de::DeserializeOwned>(json: &str) -> Result<T, JsError> {
    Ok(serde_json::from_str(json)?)
}

/// A file, and what is missing in it in plain words.
#[wasm_bindgen(getter_with_clone)]
pub struct Output {
    pub bytes: Vec<u8>,
    pub problems: Vec<String>,
}

impl From<Exported> for Output {
    fn from(e: Exported) -> Self {
        Self {
            bytes: e.bytes,
            problems: e.problems,
        }
    }
}

/// Pixels are RGBA with premultiplied alpha.
#[wasm_bindgen(getter_with_clone)]
pub struct Pixels {
    pub pixels: Vec<u8>,
    pub width: u32,
    pub height: u32,
}

#[wasm_bindgen(getter_with_clone)]
pub struct Svg {
    pub svg: String,
    pub width: f64,
    pub height: f64,
}

#[wasm_bindgen]
pub fn add_font(bytes: Vec<u8>) {
    ink_transfer::fonts::add(bytes);
}

#[wasm_bindgen]
pub struct Exporter {
    engine: Engine,
    pages: Vec<Aabb>,
}

#[wasm_bindgen]
impl Exporter {
    #[wasm_bindgen(constructor)]
    pub fn new(rnote: &[u8]) -> Result<Self, JsError> {
        let mut engine = Engine::default();
        let _ = engine.load_rnote(rnote).map_err(error)?;
        Ok(Self {
            engine,
            pages: Vec::new(),
        })
    }

    pub fn document(&self, title: &str, prefs: &str) -> Result<Output, JsError> {
        let prefs: DocPrefs = from_json(prefs)?;
        let exported = export::document(&self.engine, title, &prefs).map_err(error)?;
        Ok(exported.into())
    }

    /// Choose the order of the pages. Returns their number.
    pub fn select_pages(&mut self, order: &str) -> Result<usize, JsError> {
        let order = serde_json::from_value(order.into())?;
        self.pages = self.engine.pages_with_content(order);
        Ok(self.pages.len())
    }

    pub fn page(&self, index: usize, prefs: &str) -> Result<Output, JsError> {
        let prefs: PagePrefs = from_json(prefs)?;
        let bounds = self.pages.get(index);
        let bounds = *bounds.ok_or_else(|| JsError::new("There is no such page."))?;
        let exported = export::content(&self.engine.area_content(bounds), &prefs).map_err(error)?;
        Ok(exported.into())
    }
}

/// `content` is what `WebEngine.selection_for_export` returns.
#[wasm_bindgen]
pub fn export_selection(content: &str, prefs: &str) -> Result<Output, JsError> {
    let content: StrokeContent = from_json(content)?;
    let exported = export::content(&content, &from_json(prefs)?).map_err(error)?;
    Ok(exported.into())
}

/// Read a PNG or JPEG file.
#[wasm_bindgen]
pub fn decode_image(bytes: &[u8]) -> Result<Pixels, JsError> {
    let image = ink_transfer::xopp::decode_image(bytes).map_err(damaged)?;
    Ok(Pixels {
        pixels: image.data.to_vec(),
        width: image.pixel_width,
        height: image.pixel_height,
    })
}

/// Simplify an SVG and give its parts unique names, as desktop Rnote stores them.
#[wasm_bindgen]
pub fn normalize_svg(svg: &str) -> Result<Svg, JsError> {
    let (svg, size) = ink_transfer::svg::normalize(svg).map_err(damaged)?;
    Ok(Svg {
        svg,
        width: size[0],
        height: size[1],
    })
}

/// Convert a Xournal++ file to a .rnote file.
#[wasm_bindgen]
pub fn import_xopp(bytes: &[u8], dpi: f64) -> Result<Output, JsError> {
    let imported = ink_transfer::xopp::import(bytes, dpi).map_err(damaged)?;
    Ok(Output {
        bytes: imported.snapshot.save_as_rnote_bytes().map_err(error)?,
        problems: imported.problems,
    })
}

#[derive(Deserialize)]
struct PdfPrefs {
    page_width_perc: f64,
    page_spacing: Spacing,
    adjust_document: bool,
}

#[derive(Deserialize)]
#[serde(rename_all = "snake_case")]
enum Spacing {
    Continuous,
    OnePerDocumentPage,
}

fn pdf_error(e: PdfError) -> JsError {
    let code = match &e {
        PdfError::PasswordNeeded => "password-needed",
        PdfError::PasswordWrong => "password-wrong",
        PdfError::NotPdf => "not-supported",
        PdfError::BitmapTooLarge { .. } => "too-large",
        PdfError::Damaged(_) | PdfError::NoSuchPage { .. } => "damaged",
    };
    JsError::new(&format!("{code}: {e}"))
}

#[wasm_bindgen]
pub struct PdfFile {
    pdf: PdfDocument,
}

#[wasm_bindgen]
impl PdfFile {
    #[wasm_bindgen(constructor)]
    pub fn new(bytes: Vec<u8>, password: Option<String>) -> Result<Self, JsError> {
        let pdf = PdfDocument::open(bytes, password.as_deref()).map_err(pdf_error)?;
        Ok(Self { pdf })
    }

    pub fn page_count(&self) -> usize {
        self.pdf.page_count()
    }

    /// Where the pages from `first` up to, but not including `last` go. Five numbers for each: page,
    /// x, y, width, height.
    #[allow(clippy::too_many_arguments)]
    pub fn place(
        &self,
        prefs: &str,
        first: usize,
        last: usize,
        x: f64,
        y: f64,
        format_width: f64,
        format_height: f64,
    ) -> Result<Vec<f64>, JsError> {
        let prefs: PdfPrefs = from_json(prefs)?;
        let layout = PageLayoutPrefs {
            page_width_perc: prefs.page_width_perc.clamp(1.0, 100.0),
            page_spacing: match prefs.page_spacing {
                Spacing::Continuous => PageSpacing::Continuous,
                Spacing::OnePerDocumentPage => PageSpacing::OnePerDocumentPage,
            },
            adjust_document: prefs.adjust_document,
        };
        let format = (format_width, format_height);
        let sizes = self.pdf.page_sizes();
        let rects = ink_pdf::page_rects(sizes, Some(first..last), (x, y), format, &layout, None);
        Ok(rects
            .iter()
            .flat_map(|r| [r.page as f64, r.x, r.y, r.width, r.height])
            .collect())
    }

    pub fn page_svg(&self, index: usize) -> Result<Svg, JsError> {
        let svg = self.pdf.page_svg(index).map_err(pdf_error)?;
        let (svg, size) = ink_transfer::svg::normalize_pdf_page(&svg).map_err(damaged)?;
        Ok(Svg {
            svg,
            width: size[0],
            height: size[1],
        })
    }

    /// `scale` is in pixels per document unit for a page that gets the given width.
    pub fn page_bitmap(&self, index: usize, width: f64, scale: f64) -> Result<Pixels, JsError> {
        let size = self.pdf.page_size(index).map_err(pdf_error)?;
        let scale = scale.clamp(0.1, 10.0) * width / size.width;
        let bitmap = self.pdf.page_rgba(index, scale).map_err(pdf_error)?;
        Ok(Pixels {
            pixels: bitmap.data,
            width: bitmap.width,
            height: bitmap.height,
        })
    }
}
