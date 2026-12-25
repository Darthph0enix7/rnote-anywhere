//! Export drawings as SVG, PDF, PNG and JPEG.
//!
//! The input is a [Page]: a size in document units (96 per inch), an optional
//! background colour and an ordered list of [Item]s — recorded [DrawCmd]s, a
//! [Bitmap] or an [SvgImage]. Every exporter clips to the page.
//!
//! ```
//! use ink_compose::scene::DrawCmd;
//! use ink_export::{export_svg, Item, Page, SvgOptions};
//! use kurbo::Shape;
//!
//! let mut page = Page::new(400.0, 300.0).with_background(0xffffffff);
//! page.push(Item::Commands(vec![DrawCmd::Fill {
//!     path: kurbo::Rect::new(10.0, 10.0, 60.0, 40.0).to_path(1e-3),
//!     rgba: 0xff0000ff,
//!     even_odd: false,
//! }]));
//! let out = export_svg(&page, &SvgOptions::default()).unwrap();
//! assert!(out.svg.starts_with("<?xml"));
//! ```
//!
//! # Robustness
//!
//! Nothing here panics on bad input. A page with an unusable size returns
//! [Error::InvalidPage]. A single broken item — a bitmap with the wrong number
//! of bytes, a non-finite coordinate, an SVG that does not parse — is skipped
//! and reported in [ExportReport::issues]; the rest of the page is still
//! exported.

#![forbid(unsafe_code)]

mod export;
mod ids;
mod model;
mod pdf;
mod raster;
mod svg;
mod svgembed;

pub use ink_compose::scene::DrawCmd;
pub use model::{Bitmap, ExportIssue, Item, Page, SvgImage};

/// An error that stops an export.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Error {
    /// The page size is not a positive finite number.
    InvalidPage(String),
    /// A requested raster size cannot be allocated or would overflow.
    TooLarge(String),
    /// A bitmap to be encoded has a bad shape or length.
    InvalidBitmap(String),
    /// The PDF could not be finished.
    Pdf(String),
    /// No pages were given to the PDF export.
    NoPages,
    /// An option has an invalid value.
    InvalidOption(String),
}

impl std::fmt::Display for Error {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Error::InvalidPage(m) => write!(f, "invalid page: {m}"),
            Error::TooLarge(m) => write!(f, "size too large: {m}"),
            Error::InvalidBitmap(m) => write!(f, "invalid bitmap: {m}"),
            Error::Pdf(m) => write!(f, "PDF failed: {m}"),
            Error::NoPages => write!(f, "no pages to export"),
            Error::InvalidOption(m) => write!(f, "invalid option: {m}"),
        }
    }
}

impl std::error::Error for Error {}

/// The result type of every exporter.
pub type Result<T> = std::result::Result<T, Error>;

/// Why an SVG image in a PDF was rasterised instead of drawn as vector
/// content.
///
/// Blend modes, isolation and group opacity are drawn as PDF transparency
/// groups, embedded JPEG/PNG/GIF/WebP bitmaps are embedded as images (or
/// decoded to pixels), and text is drawn as outlines, so none of those
/// rasterise. A rasterised image that then cannot be drawn at all is an
/// issue, not a reason.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RasterisedReason {
    /// The image uses a filter.
    Filter,
    /// The image uses a mask.
    Mask,
    /// The image uses a pattern.
    Pattern,
}

impl std::fmt::Display for RasterisedReason {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        let s = match self {
            RasterisedReason::Filter => "SVG filter",
            RasterisedReason::Mask => "SVG mask",
            RasterisedReason::Pattern => "SVG pattern",
        };
        f.write_str(s)
    }
}

/// One SVG image that became a bitmap in the PDF.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Rasterised {
    /// Index of the item in its page's item list.
    pub item: usize,
    /// The item's index among the exported pages.
    pub page: usize,
    /// Why it was rasterised.
    pub reason: RasterisedReason,
}

/// What an export skipped or could not keep as vector content.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct ExportReport {
    /// Items that were skipped, with the reason, ordered by item; and items
    /// that were drawn with something left out — an SVG image whose text no
    /// supplied font covers is exported without those glyphs, and an image
    /// whose embedded bitmap does not decode is exported without it. Every
    /// item that is not drawn in full appears here.
    pub issues: Vec<ExportIssue>,
    /// Distinct bitmaps embedded.
    pub bitmaps_embedded: usize,
    /// SVG images drawn (vector in the PDF; counted as drawn in SVG, PNG and
    /// JPEG, which always draw them).
    pub svg_groups: usize,
    /// SVG images that became bitmaps, with the reason (PDF only; the other
    /// formats draw SVG images with resvg or embed them).
    pub rasterised: Vec<Rasterised>,
    /// Pages written.
    pub pages: usize,
}

/// The fonts available to `<text>` inside SVG images, parsed once and
/// shared by every export that uses them.
///
/// Browsers have no system fonts, so text inside an SVG image only draws when
/// its font is in the set. The same set is used for SVG, PDF, PNG and JPEG
/// output. Glyphs no font covers are dropped and listed in
/// [ExportReport::issues].
///
/// Cheap to clone (it wraps one shared font database); build one with
/// [`Fonts::new`] and pass `fonts: fonts.clone()` in each export's options.
/// The default is an empty set. Generic family names in the SVG map to
/// Source Serif 4 (`serif`), Source Sans 3 (`sans-serif`) and Source Code Pro
/// (`monospace`) when those faces are in the set; otherwise usvg's usual
/// matching is used.
#[derive(Debug, Clone, Default)]
pub struct Fonts {
    db: std::sync::Arc<usvg::fontdb::Database>,
}

impl Fonts {
    /// Parses the given font files (TrueType, OpenType or a collection).
    /// Files that do not parse are ignored.
    pub fn new(files: impl IntoIterator<Item = Vec<u8>>) -> Self {
        let mut db = usvg::fontdb::Database::new();
        for file in files {
            db.load_font_data(file);
        }
        if !db.is_empty() {
            // Map the generic families to the bundled faces when present.
            let mut map = |generic: fn(&mut usvg::fontdb::Database, String), names: &[&str]| {
                for name in names {
                    if db
                        .faces()
                        .any(|f| f.families.iter().any(|(fam, _)| fam == name))
                    {
                        generic(&mut db, (*name).to_string());
                        break;
                    }
                }
            };
            map(
                usvg::fontdb::Database::set_serif_family,
                &["Source Serif 4", "Source Serif"],
            );
            map(
                usvg::fontdb::Database::set_sans_serif_family,
                &["Source Sans 3", "Source Sans Pro"],
            );
            map(
                usvg::fontdb::Database::set_monospace_family,
                &["Source Code Pro"],
            );
        }
        Self {
            db: std::sync::Arc::new(db),
        }
    }

    /// The number of font faces in the set.
    pub fn face_count(&self) -> usize {
        self.db.len()
    }

    /// Whether the set has no fonts.
    pub fn is_empty(&self) -> bool {
        self.db.is_empty()
    }

    /// usvg options that use this font set. The database is shared, not
    /// copied.
    pub fn options(&self) -> usvg::Options<'static> {
        usvg::Options {
            fontdb: std::sync::Arc::clone(&self.db),
            ..Default::default()
        }
    }
}

/// Options for SVG output.
#[derive(Debug, Clone, Default)]
pub struct SvgOptions {
    /// Fonts available to `<text>` in SVG images.
    pub fonts: Fonts,
}

/// What an SVG export produced.
#[derive(Debug, Clone, Default)]
pub struct SvgOutput {
    /// The standalone SVG file, UTF-8.
    pub svg: String,
    /// The report.
    pub report: ExportReport,
}

/// Options for PDF output.
#[derive(Debug, Clone, Default)]
pub struct PdfOptions {
    /// Document title. An empty title writes no title.
    pub title: Option<String>,
    /// Pixels per document unit for SVG images that have to be rasterised.
    /// Defaults to 2.0 when `None` or when the value is not positive.
    pub raster_scale: Option<f64>,
    /// Fonts available to `<text>` in SVG images (outlined, so the PDF text
    /// is vector).
    pub fonts: Fonts,
}

impl PdfOptions {
    /// The scale used for rasterised SVG fallbacks.
    pub(crate) fn raster_scale(&self) -> f64 {
        match self.raster_scale {
            Some(s) if s.is_finite() && s > 0.0 => s,
            _ => 2.0,
        }
    }
}

/// A rectangle in document units that limits a raster export.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Area {
    /// Left edge.
    pub x: f64,
    /// Top edge.
    pub y: f64,
    /// Width.
    pub width: f64,
    /// Height.
    pub height: f64,
}

impl Area {
    /// The whole page.
    pub fn of_page(page: &Page) -> Self {
        Self {
            x: 0.0,
            y: 0.0,
            width: page.width,
            height: page.height,
        }
    }

    /// The area intersected with the page. Returns `None` when nothing of the
    /// page is left.
    pub fn clip_to(&self, page: &Page) -> Result<Option<Area>> {
        if !(self.x.is_finite()
            && self.y.is_finite()
            && self.width.is_finite()
            && self.height.is_finite())
        {
            return Err(Error::InvalidOption("area is not finite".to_string()));
        }
        if self.width <= 0.0 || self.height <= 0.0 {
            return Err(Error::InvalidOption(format!(
                "area {}x{} is not positive",
                self.width, self.height
            )));
        }
        let x0 = self.x.max(0.0);
        let y0 = self.y.max(0.0);
        let x1 = (self.x + self.width).min(page.width);
        let y1 = (self.y + self.height).min(page.height);
        if x1 <= x0 || y1 <= y0 {
            return Ok(None);
        }
        Ok(Some(Area {
            x: x0,
            y: y0,
            width: x1 - x0,
            height: y1 - y0,
        }))
    }
}

/// Options for PNG output.
#[derive(Debug, Clone)]
pub struct PngOptions {
    /// Pixels per document unit.
    pub scale: f64,
    /// The part of the page to draw. `None` draws the whole page.
    pub area: Option<Area>,
    /// Fonts available to `<text>` in SVG images.
    pub fonts: Fonts,
}

impl Default for PngOptions {
    fn default() -> Self {
        Self {
            scale: 1.0,
            area: None,
            fonts: Fonts::default(),
        }
    }
}

/// Options for JPEG output.
#[derive(Debug, Clone)]
pub struct JpegOptions {
    /// Pixels per document unit.
    pub scale: f64,
    /// JPEG quality, 1 to 100.
    pub quality: u8,
    /// The part of the page to draw. `None` draws the whole page.
    pub area: Option<Area>,
    /// Fonts available to `<text>` in SVG images.
    pub fonts: Fonts,
}

impl Default for JpegOptions {
    fn default() -> Self {
        Self {
            scale: 1.0,
            quality: 85,
            area: None,
            fonts: Fonts::default(),
        }
    }
}

/// What a raster export produced.
#[derive(Debug, Clone)]
pub struct RasterOutput {
    /// The encoded file.
    pub bytes: Vec<u8>,
    /// Pixel width.
    pub width: u32,
    /// Pixel height.
    pub height: u32,
    /// The report.
    pub report: ExportReport,
}

/// Exports one page as a standalone SVG file.
pub fn export_svg(page: &Page, options: &SvgOptions) -> Result<SvgOutput> {
    let mut report = ExportReport::default();
    let svg = svg::svg_string(page, options, &mut report)?;
    report.pages = 1;
    Ok(SvgOutput { svg, report })
}

/// Exports several pages as one PDF document.
pub fn export_pdf(pages: &[Page], options: &PdfOptions) -> Result<(Vec<u8>, ExportReport)> {
    pdf::export_pdf(pages, options)
}

/// Exports one page as PNG.
pub fn export_png(page: &Page, options: &PngOptions) -> Result<RasterOutput> {
    raster::export_png(page, options)
}

/// Exports one page as JPEG. Transparent pixels are drawn on white.
pub fn export_jpeg(page: &Page, options: &JpegOptions) -> Result<RasterOutput> {
    raster::export_jpeg(page, options)
}

/// Converts premultiplied RGBA8 pixels to straight alpha in place.
pub fn premultiply_to_straight_in_place(pixels: &mut [u8]) {
    for px in pixels.chunks_exact_mut(4) {
        let a = px[3] as u32;
        if a == 0 {
            px[0] = 0;
            px[1] = 0;
            px[2] = 0;
            continue;
        }
        if a == 255 {
            continue;
        }
        px[0] = ((px[0] as u32 * 255 + a / 2) / a).min(255) as u8;
        px[1] = ((px[1] as u32 * 255 + a / 2) / a).min(255) as u8;
        px[2] = ((px[2] as u32 * 255 + a / 2) / a).min(255) as u8;
    }
}

/// Returns straight-alpha RGBA8 pixels from premultiplied ones.
pub(crate) fn premul_to_straight(pixels: &[u8]) -> Vec<u8> {
    let mut out = pixels.to_vec();
    premultiply_to_straight_in_place(&mut out);
    out
}
