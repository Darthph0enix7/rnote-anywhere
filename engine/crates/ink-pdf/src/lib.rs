//! PDF page import for the Web v2 engine.
//!
//! Turns pages of a PDF file into the two things the editor imports: SVG text
//! (upstream's vector import, `VectorImage`) or RGBA8 bitmaps (upstream's
//! bitmap import, `BitmapImage`). Placement of the imported pages on the
//! document follows upstream's `PdfImportPrefs`.
//!
//! The PDF is parsed once in [`PdfDocument::open`]; pages are then requested one
//! at a time so that a caller can show progress or stop between pages. Nothing
//! in here panics on damaged files: a panic while parsing or interpreting a
//! page is turned into [`PdfError::Damaged`].
//!
//! This crate deliberately does not depend on the engine: the caller places the
//! returned data into its own document model.

use std::panic::{AssertUnwindSafe, catch_unwind};

use hayro::RenderSettings;
use hayro::hayro_interpret::InterpreterSettings;
use hayro::hayro_syntax::page::{Page, Rotation};
use hayro::hayro_syntax::{DecryptionError, LoadPdfError, Pdf, PdfData};
use hayro::vello_cpu::color::AlphaColor;

/// Upstream `Stroke::IMPORT_OFFSET_DEFAULT` (`crates/rnote-engine/src/strokes/stroke.rs:209`):
/// the continuous spacing adds half of its y component.
pub const IMPORT_OFFSET_DEFAULT: (f64, f64) = (32.0, 32.0);

/// Largest bitmap edge in pixels (hayro's viewport settings are `u16`).
pub const MAX_BITMAP_EDGE: u32 = 16_384;

/// Largest RGBA8 bitmap in bytes: 256 MiB, about 7900 x 7900 pixels. The browser
/// (wasm32) has a 4 GiB address space for everything, so a request above this is
/// refused with [`PdfError::BitmapTooLarge`] rather than risking an abort.
pub const MAX_BITMAP_BYTES: u64 = 256 * 1024 * 1024;

/// Why a PDF could not be read or a page could not be produced.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum PdfError {
    /// The file is encrypted and needs a password.
    PasswordNeeded,
    /// A password was supplied and it is wrong.
    PasswordWrong,
    /// The bytes are not a PDF file.
    NotPdf,
    /// The file is a PDF but it is damaged, unreadable or out of bounds.
    Damaged(String),
    /// A page index is out of range for this document.
    NoSuchPage { index: usize, pages: usize },
    /// The requested bitmap is too large to be allocated.
    BitmapTooLarge { width: u32, height: u32 },
}

impl std::fmt::Display for PdfError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::PasswordNeeded => f.write_str("the PDF is encrypted and needs a password"),
            Self::PasswordWrong => f.write_str("the PDF password is wrong"),
            Self::NotPdf => f.write_str("the file is not a PDF"),
            Self::Damaged(why) => write!(f, "the PDF is damaged: {why}"),
            Self::NoSuchPage { index, pages } => {
                write!(f, "the PDF has no page {index} (it has {pages} pages)")
            }
            Self::BitmapTooLarge { width, height } => {
                write!(f, "a {width} x {height} bitmap is too large to allocate")
            }
        }
    }
}

impl std::error::Error for PdfError {}

/// Size of one page in PDF points, with the crop box and rotation applied.
///
/// This is `hayro`'s `Page::render_dimensions` (`hayro-syntax/src/page.rs`): the
/// intersection of crop box and media box, at least 1 point per edge, A4 for a
/// zero-area page, and width and height swapped for 90 and 270 degree rotation.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct PageSize {
    /// Width in PDF points (1/72 inch).
    pub width: f64,
    /// Height in PDF points (1/72 inch).
    pub height: f64,
    /// Page rotation in degrees clockwise: 0, 90, 180 or 270.
    pub rotation: u16,
}

/// How pages are laid out on the document.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum PageSpacing {
    /// Pages follow each other with 16 points between them (half of the y
    /// component of [`IMPORT_OFFSET_DEFAULT`]).
    #[default]
    Continuous,
    /// Every PDF page starts on a new document page, `format_height` apart.
    OnePerDocumentPage,
}

/// Upstream's `PdfImportPrefs` (`crates/rnote-engine/src/engine/import.rs:83`) with
/// the same defaults.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct PageLayoutPrefs {
    /// Page width as a percentage of the format width; ignored when
    /// `adjust_document` is set. Default 50.
    pub page_width_perc: f64,
    /// Spacing between pages; ignored when `adjust_document` is set. Default
    /// continuous.
    pub page_spacing: PageSpacing,
    /// Take the whole format width instead of `page_width_perc`, and place the
    /// pages at the origin. Default false.
    pub adjust_document: bool,
}

impl Default for PageLayoutPrefs {
    fn default() -> Self {
        Self {
            page_width_perc: 50.0,
            page_spacing: PageSpacing::Continuous,
            adjust_document: false,
        }
    }
}

/// A rectangle on the document: `x` and `y` of the top-left corner and the
/// size, in document coordinates.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct PageRect {
    /// Page index in the PDF.
    pub page: usize,
    pub x: f64,
    pub y: f64,
    pub width: f64,
    pub height: f64,
}

/// RGBA8 pixels of a rendered page, in memory order R, G, B, A with
/// premultiplied alpha, the layout of `vello_cpu::Pixmap`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RgbaBitmap {
    pub width: u32,
    pub height: u32,
    /// `width * height * 4` bytes, RGBA in memory order, premultiplied.
    pub data: Vec<u8>,
}

/// One parsed PDF. Open once, then ask for pages.
pub struct PdfDocument {
    pdf: Pdf,
    sizes: Vec<PageSize>,
}

impl std::fmt::Debug for PdfDocument {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("PdfDocument")
            .field("pages", &self.sizes.len())
            .field("sizes", &self.sizes)
            .finish()
    }
}

fn has_pdf_header(bytes: &[u8]) -> bool {
    // PDF 1.7 allows the header within the first 1024 bytes (ISO 32000-2 within
    // 4096). Bytes without the marker at all are not a PDF; bytes with it that
    // cannot be parsed are damaged.
    let head = &bytes[..bytes.len().min(4096)];
    head.windows(5).any(|w| w == b"%PDF-")
}

impl PdfDocument {
    /// Open a PDF from its bytes, with an optional password.
    ///
    /// `Err(PasswordNeeded)` when the file is encrypted and no password was
    /// given, `Err(PasswordWrong)` when a password was given and rejected,
    /// `Err(NotPdf)` when the bytes are not a PDF, and `Err(Damaged)`
    /// otherwise.
    ///
    /// `hayro` reports an empty password and a wrong password for an encrypted
    /// file the same way (`DecryptionError::PasswordProtected`), so a password is
    /// only called wrong when one was actually supplied.
    pub fn open(bytes: Vec<u8>, password: Option<&str>) -> Result<Self, PdfError> {
        if !has_pdf_header(&bytes) {
            return Err(PdfError::NotPdf);
        }
        let data: PdfData = bytes.into();
        let result = match password {
            Some(password) => catch_unwind(AssertUnwindSafe(|| {
                Pdf::new_with_password(data.clone(), password)
            })),
            None => catch_unwind(AssertUnwindSafe(|| Pdf::new(data.clone()))),
        };
        let pdf = match result {
            Ok(Ok(pdf)) => pdf,
            Ok(Err(LoadPdfError::Decryption(DecryptionError::PasswordProtected))) => {
                return Err(if password.is_some() {
                    PdfError::PasswordWrong
                } else {
                    PdfError::PasswordNeeded
                });
            }
            Ok(Err(LoadPdfError::Decryption(other))) => {
                return Err(PdfError::Damaged(format!("encryption: {other:?}")));
            }
            Ok(Err(LoadPdfError::Invalid)) => {
                return Err(PdfError::Damaged("invalid structure".into()));
            }
            Err(_) => return Err(PdfError::Damaged("parser panicked".into())),
        };

        // Reading the page tree and the sizes up front is what fails first on a
        // damaged file, and it makes later page requests cheap.
        let count = pdf.pages().len();
        let sizes = catch_unwind(AssertUnwindSafe(|| {
            let pages = pdf.pages();
            (0..count)
                .map(|i| {
                    let page = pages.get(i)?;
                    let (width, height) = page.render_dimensions();
                    let rotation = match page.rotation() {
                        Rotation::None => 0,
                        Rotation::Horizontal => 90,
                        Rotation::Flipped => 180,
                        Rotation::FlippedHorizontal => 270,
                    };
                    Some(PageSize {
                        width: width as f64,
                        height: height as f64,
                        rotation,
                    })
                })
                .collect::<Vec<_>>()
        }))
        .map_err(|_| PdfError::Damaged("page tree panicked".into()))?;
        let mut fixed = Vec::with_capacity(count);
        for (i, size) in sizes.into_iter().enumerate() {
            fixed.push(size.ok_or_else(|| PdfError::Damaged(format!("page {i} is unreadable")))?);
        }
        Ok(Self { pdf, sizes: fixed })
    }

    /// Number of pages.
    pub fn page_count(&self) -> usize {
        self.sizes.len()
    }

    /// Size of one page in PDF points, with rotation and crop box applied.
    pub fn page_size(&self, index: usize) -> Result<PageSize, PdfError> {
        self.sizes.get(index).copied().ok_or(PdfError::NoSuchPage {
            index,
            pages: self.sizes.len(),
        })
    }

    /// Sizes of all pages, in order.
    pub fn page_sizes(&self) -> &[PageSize] {
        &self.sizes
    }

    /// One page as SVG text, converted the way upstream's vector import does it
    /// (`VectorImage::from_pdf_bytes`, `rnote-engine/src/strokes/vectorimage.rs:207`)
    /// through `hayro_svg::convert` with a white background.
    ///
    /// hayro-svg writes `viewBox`, `width` and `height` from the page's
    /// `render_dimensions()`, so the SVG's intrinsic size equals the page's
    /// [`PageSize`], and its background rectangle is white (`bg_color`).
    pub fn page_svg(&self, index: usize) -> Result<String, PdfError> {
        let page = self.page(index)?;
        let interpreter_settings = InterpreterSettings::default();
        let render_settings = hayro_svg::SvgRenderSettings {
            bg_color: [255, 255, 255, 255],
        };
        catch_unwind(AssertUnwindSafe(|| {
            hayro_svg::convert(page, &interpreter_settings, &render_settings)
        }))
        .map_err(|_| PdfError::Damaged(format!("interpretation of page {index} panicked")))
    }

    /// One page as RGBA8 pixels at `scale`, with a white background, the way
    /// upstream's bitmap import does it (`BitmapImage::from_pdf_bytes`,
    /// `rnote-engine/src/strokes/bitmapimage.rs:130`) through `hayro::render`.
    ///
    /// The pixel size is `ceil(width * scale) x ceil(height * scale)`, matching
    /// upstream's `width: Some(ceil(bitmap_scalefactor * width))`. Pixels are
    /// **premultiplied** RGBA in R, G, B, A memory order. The opaque white
    /// background is painted first, so every pixel ends up with alpha 255.
    ///
    /// Requests with an edge above [`MAX_BITMAP_EDGE`], a non-finite or
    /// non-positive scale, or more than [`MAX_BITMAP_BYTES`] of RGBA bytes are
    /// refused with [`PdfError::BitmapTooLarge`] before allocating.
    pub fn page_rgba(&self, index: usize, scale: f64) -> Result<RgbaBitmap, PdfError> {
        let page = self.page(index)?;
        let size = self.sizes[index];
        let too_large = |w: f64, h: f64| PdfError::BitmapTooLarge {
            width: w.clamp(0.0, f64::from(u32::MAX)) as u32,
            height: h.clamp(0.0, f64::from(u32::MAX)) as u32,
        };
        if !scale.is_finite() || scale <= 0.0 {
            return Err(too_large(0.0, 0.0));
        }
        let width_f = (size.width * scale).ceil();
        let height_f = (size.height * scale).ceil();
        if !width_f.is_finite() || !height_f.is_finite() {
            return Err(too_large(0.0, 0.0));
        }
        if width_f > f64::from(MAX_BITMAP_EDGE) || height_f > f64::from(MAX_BITMAP_EDGE) {
            return Err(too_large(width_f, height_f));
        }
        let width = width_f as u32;
        let height = height_f as u32;
        if width == 0 || height == 0 {
            return Err(too_large(width_f, height_f));
        }
        let byte_len = u64::from(width)
            .checked_mul(u64::from(height))
            .and_then(|px| px.checked_mul(4))
            .ok_or_else(|| too_large(width_f, height_f))?;
        if byte_len > MAX_BITMAP_BYTES.min(u64::from(u32::MAX)) {
            return Err(too_large(width_f, height_f));
        }
        // The edge limit keeps the viewport inside hayro's u16 settings.
        let render_settings = RenderSettings {
            x_scale: scale as f32,
            y_scale: scale as f32,
            width: Some(width as u16),
            height: Some(height as u16),
            bg_color: AlphaColor::WHITE,
        };
        let interpreter_settings = InterpreterSettings::default();
        let pixmap = catch_unwind(AssertUnwindSafe(|| {
            hayro::render(page, &interpreter_settings, &render_settings)
        }))
        .map_err(|_| PdfError::Damaged(format!("rendering of page {index} panicked")))?;
        let (pix_w, pix_h) = (pixmap.width(), pixmap.height());
        if pix_w != width as u16 || pix_h != height as u16 {
            return Err(PdfError::Damaged(format!(
                "rendered page {index} has size {pix_w} x {pix_h}, expected {width} x {height}"
            )));
        }
        let data = pixmap.data_as_u8_slice().to_vec();
        if data.len() != byte_len as usize {
            return Err(PdfError::Damaged(format!(
                "rendered page {index} returned {} bytes, expected {byte_len}",
                data.len()
            )));
        }
        Ok(RgbaBitmap {
            width,
            height,
            data,
        })
    }

    fn page(&self, index: usize) -> Result<&Page<'_>, PdfError> {
        if index >= self.sizes.len() {
            return Err(PdfError::NoSuchPage {
                index,
                pages: self.sizes.len(),
            });
        }
        catch_unwind(AssertUnwindSafe(|| self.pdf.pages().get(index)))
            .ok()
            .flatten()
            .ok_or_else(|| PdfError::Damaged(format!("page {index} is unreadable")))
    }
}

/// Zoom applied to every page of an import, from the first page of the
/// document: `page_width / first_page_width`, where `page_width` is the format
/// width for `adjust_document`, otherwise `format_width * page_width_perc / 100`.
///
/// This is upstream's `page_zoom` (`vectorimage.rs:237`, `bitmapimage.rs:157`);
/// it is what makes all pages of an import share the first page's width ratio.
/// `None` when there is no page or the inputs cannot give a finite positive zoom.
pub fn page_zoom(
    pages: &[PageSize],
    format_size: (f64, f64),
    prefs: &PageLayoutPrefs,
) -> Option<f64> {
    let first = pages.first()?;
    let (format_width, _) = format_size;
    let page_width = if prefs.adjust_document {
        format_width
    } else {
        format_width * (prefs.page_width_perc / 100.0)
    };
    if !page_width.is_finite() || page_width <= 0.0 || first.width <= 0.0 {
        return None;
    }
    Some(page_width / first.width)
}

/// Pixel scale of a bitmap import page of width `width` (document units):
/// upstream renders with `bitmap_scalefactor * page_zoom` and a viewport of
/// `ceil(bitmap_scalefactor * width) x ceil(bitmap_scalefactor * height)`
/// (`bitmapimage.rs:177`). Returns `(x_scale, pixel_width, pixel_height)`.
pub fn bitmap_scale(
    width: f64,
    height: f64,
    page_zoom: f64,
    bitmap_scalefactor: f64,
) -> (f64, u32, u32) {
    let scale = bitmap_scalefactor * page_zoom;
    let pixel_width = (bitmap_scalefactor * width).ceil();
    let pixel_height = (bitmap_scalefactor * height).ceil();
    let clamp = |v: f64| {
        if v.is_finite() && v > 0.0 {
            v.min(f64::from(u32::MAX)) as u32
        } else {
            0
        }
    };
    (scale, clamp(pixel_width), clamp(pixel_height))
}

/// Place pages on the document exactly as upstream's PDF import does
/// (`VectorImage::from_pdf_bytes`, `bitmapimage.rs:130`):
///
/// * The zoom is derived once from the **first page of the document**; see
///   [`page_zoom`]. Every page gets `PageSize * zoom` size.
/// * All pages share `x = insert_pos.x`; `y` starts at `insert_pos.y`.
/// * After each page `y` advances by the page's **unbordered** height for
///   `adjust_document`, by `height + 16` points (half of
///   `IMPORT_OFFSET_DEFAULT.y`) for `Continuous`, and by exactly
///   `format_height` for `OnePerDocumentPage` (upstream ignores the page height
///   there).
/// * With `adjust_document` the position is the origin `(0, 0)`: upstream
///   sets `insert_pos` to zeros for that case
///   (`rnote-engine/src/engine/import.rs:243`).
///
/// The page index range works on the PDF's page list. Indices outside the
/// document are skipped: upstream's vector import does that with `filter_map`
/// (`vectorimage.rs:244`) while its bitmap import returns an error on them; we
/// follow the vector import.
///
/// `border` is an optional page border in document units. **This is our
/// extension**: upstream has a `TODO: implement drawing page borders`
/// (`bitmapimage.rs:185`) and never drew them. A border of `b` expands each
/// page's rectangle by `b` on every side, so neighbouring pages in continuous
/// spacing stay 16 points apart (each side gives `b` inwards). Borders do not
/// change the page size used for the y advance. `None` or a non-positive value
/// means no border.
///
/// The rectangles are plain data so that this can be tested without a PDF.
pub fn page_rects(
    pages: &[PageSize],
    page_range: Option<std::ops::Range<usize>>,
    insert_pos: (f64, f64),
    format_size: (f64, f64),
    prefs: &PageLayoutPrefs,
    border: Option<f64>,
) -> Vec<PageRect> {
    let Some(zoom) = page_zoom(pages, format_size, prefs) else {
        return Vec::new();
    };
    let (_, format_height) = format_size;
    let (x, mut y) = if prefs.adjust_document {
        (0.0, 0.0)
    } else {
        insert_pos
    };
    let border = border.filter(|b| b.is_finite() && *b > 0.0).unwrap_or(0.0);
    let range = page_range.unwrap_or(0..pages.len());
    let mut rects = Vec::new();
    for page in range {
        let Some(size) = pages.get(page) else {
            continue;
        };
        let width = size.width * zoom;
        let height = size.height * zoom;
        rects.push(PageRect {
            page,
            x: x - border,
            y: y - border,
            width: width + 2.0 * border,
            height: height + 2.0 * border,
        });
        y += if prefs.adjust_document {
            height
        } else {
            match prefs.page_spacing {
                PageSpacing::Continuous => height + IMPORT_OFFSET_DEFAULT.1 * 0.5,
                PageSpacing::OnePerDocumentPage => format_height,
            }
        };
    }
    rects
}
