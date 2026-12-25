//! Input model: what a page contains.
//!
//! A page is a size in document units (there are 96 per inch), an optional
//! background colour and an ordered list of items. An item is either a list of
//! recorded drawing commands ([DrawCmd]) or an image.
//!
//! Nothing in here is validated. Validation happens when exporting, so that
//! one broken item is skipped and reported instead of failing the export.

use ink_compose::scene::DrawCmd;
use kurbo::Affine;

/// A page to export.
#[derive(Debug, Clone, Default)]
pub struct Page {
    /// Width in document units (96 per inch).
    pub width: f64,
    /// Height in document units (96 per inch).
    pub height: f64,
    /// The background colour as `0xRRGGBBAA`, not premultiplied. `None` leaves
    /// the page transparent.
    pub background: Option<u32>,
    /// The items, in drawing order.
    pub items: Vec<Item>,
}

impl Page {
    /// An empty page of the given size.
    pub fn new(width: f64, height: f64) -> Self {
        Self {
            width,
            height,
            background: None,
            items: Vec::new(),
        }
    }

    /// Sets the background colour.
    pub fn with_background(mut self, rgba: u32) -> Self {
        self.background = Some(rgba);
        self
    }

    /// Adds an item.
    pub fn push(&mut self, item: Item) {
        self.items.push(item);
    }
}

/// One item of a page.
#[derive(Debug, Clone)]
pub enum Item {
    /// Recorded drawing commands, replayed through the platform.
    Commands(Vec<DrawCmd>),
    /// A raster image.
    Bitmap(Bitmap),
    /// An SVG image.
    Svg(SvgImage),
}

/// A raster image.
///
/// The image is placed like upstream's `Rectangle`: the affine places the
/// rectangle that is centred on its origin and spans the half extents on both
/// axes. Pixels are RGBA8 with **premultiplied** alpha, row major, tightly
/// packed (4 bytes per pixel).
#[derive(Debug, Clone)]
pub struct Bitmap {
    /// Pixel width.
    pub width: u32,
    /// Pixel height.
    pub height: u32,
    /// Pixels, `width * height * 4` bytes, premultiplied RGBA.
    pub pixels: Vec<u8>,
    /// Half extents in document units.
    pub half_extents: [f64; 2],
    /// Where the rectangle is and how it is rotated, scaled or sheared.
    pub affine: Affine,
}

impl Bitmap {
    /// The affine that maps the bitmap's pixel rectangle
    /// `(0,0)..(width,height)` onto the page.
    pub fn placement(&self) -> kurbo::Affine {
        placement(
            self.width as f64,
            self.height as f64,
            &self.half_extents,
            self.affine,
        )
    }

    /// Checks that the fields can be drawn. Returns a reason when they cannot.
    pub fn check(&self) -> Result<(), String> {
        if self.width == 0 || self.height == 0 {
            return Err(format!(
                "bitmap has zero size ({}x{})",
                self.width, self.height
            ));
        }
        let need = (self.width as u64)
            .checked_mul(self.height as u64)
            .and_then(|n| n.checked_mul(4));
        match need {
            Some(need) if need == self.pixels.len() as u64 => {}
            Some(need) => {
                return Err(format!(
                    "bitmap is {}x{} and needs {} bytes, got {}",
                    self.width,
                    self.height,
                    need,
                    self.pixels.len()
                ));
            }
            None => return Err("bitmap size overflows".to_string()),
        }
        if !finite2(self.half_extents) {
            return Err("bitmap half extents are not finite".to_string());
        }
        if self.half_extents[0] < 0.0 || self.half_extents[1] < 0.0 {
            return Err("bitmap half extents are negative".to_string());
        }
        affine::check(&self.affine, "bitmap affine")?;
        Ok(())
    }
}

/// An SVG image.
///
/// The source is placed like upstream's `VectorImage`: the affine places the
/// rectangle centred on its origin with the given half extents, which is also
/// where a root `<svg>` with its own `x`/`y`/`width`/`height` goes.
#[derive(Debug, Clone)]
pub struct SvgImage {
    /// The SVG source text.
    pub source: String,
    /// Intrinsic size of the source in its own units, used when the source has
    /// no view box of its own. The rectangle is not scaled to it.
    pub intrinsic_size: [f64; 2],
    /// Half extents in document units.
    pub half_extents: [f64; 2],
    /// Where the rectangle is and how it is rotated, scaled or sheared.
    pub affine: Affine,
}

impl SvgImage {
    /// The affine that maps the source's own size `(0,0)..(tree size)` onto
    /// the page.
    pub fn placement(&self, source: [f64; 2]) -> kurbo::Affine {
        placement(source[0], source[1], &self.half_extents, self.affine)
    }

    /// Checks that the fields can be drawn. Returns a reason when they cannot.
    pub fn check(&self) -> Result<(), String> {
        if self.source.trim().is_empty() {
            return Err("SVG image has no source".to_string());
        }
        if !finite2(self.half_extents) {
            return Err("SVG image half extents are not finite".to_string());
        }
        if self.half_extents[0] < 0.0 || self.half_extents[1] < 0.0 {
            return Err("SVG image half extents are negative".to_string());
        }
        if !finite2(self.intrinsic_size) {
            return Err("SVG image intrinsic size is not finite".to_string());
        }
        affine::check(&self.affine, "SVG image affine")?;
        Ok(())
    }
}

/// Checks an affine for finite coefficients.
pub(crate) mod affine {
    use kurbo::Affine;

    pub fn check(a: &Affine, what: &str) -> Result<(), String> {
        let c = a.as_coeffs();
        if c.iter().all(|v| v.is_finite()) {
            Ok(())
        } else {
            Err(format!("{what} is not finite"))
        }
    }
}

/// Maps a source rectangle `(0,0)..(sw,sh)` onto the placed rectangle centred
/// on its origin with the half extents, then through the item's affine. This
/// is how upstream places a `Rectangle`: the affine positions the rectangle,
/// and the source content is stretched to fill it.
pub(crate) fn placement(sw: f64, sh: f64, half_extents: &[f64; 2], affine: Affine) -> Affine {
    let (hx, hy) = (half_extents[0], half_extents[1]);
    let sx = if sw > 0.0 { 2.0 * hx / sw } else { 0.0 };
    let sy = if sh > 0.0 { 2.0 * hy / sh } else { 0.0 };
    affine * Affine::translate((-hx, -hy)) * Affine::scale_non_uniform(sx, sy)
}

pub(crate) fn finite2(v: [f64; 2]) -> bool {
    v[0].is_finite() && v[1].is_finite()
}

impl Page {
    /// Checks the page size and skips items that cannot be drawn, reporting
    /// each one. The returned items are the ones that should be drawn.
    pub(crate) fn checked_items(&self) -> (Vec<(usize, &Item)>, Vec<ExportIssue>) {
        let mut kept = Vec::with_capacity(self.items.len());
        let mut issues = Vec::new();
        for (i, item) in self.items.iter().enumerate() {
            let result = match item {
                Item::Commands(cmds) => check_commands(cmds),
                Item::Bitmap(bitmap) => bitmap.check(),
                Item::Svg(svg) => svg.check(),
            };
            match result {
                Ok(()) => kept.push((i, item)),
                Err(reason) => issues.push(ExportIssue { item: i, reason }),
            }
        }
        (kept, issues)
    }
}

/// Checks the coordinates of every command.
pub(crate) fn check_commands(cmds: &[DrawCmd]) -> Result<(), String> {
    for (i, cmd) in cmds.iter().enumerate() {
        match cmd {
            DrawCmd::Save | DrawCmd::Restore => {}
            DrawCmd::Transform(a) => affine::check(a, &format!("command {i} transform"))?,
            DrawCmd::Clip(path) => {
                check_path(path).map_err(|e| format!("command {i} clip: {e}"))?
            }
            DrawCmd::Fill { path, .. } => {
                check_path(path).map_err(|e| format!("command {i} fill: {e}"))?
            }
            DrawCmd::Stroke { path, width, .. } => {
                check_path(path).map_err(|e| format!("command {i} stroke: {e}"))?;
                if !width.is_finite() {
                    return Err(format!("command {i} stroke width is not finite"));
                }
            }
        }
    }
    Ok(())
}

pub(crate) fn check_path(path: &kurbo::BezPath) -> Result<(), String> {
    let finite = |p: &kurbo::Point| p.x.is_finite() && p.y.is_finite();
    for el in path.elements() {
        let ok = match el {
            kurbo::PathEl::MoveTo(p) | kurbo::PathEl::LineTo(p) => finite(p),
            kurbo::PathEl::QuadTo(a, b) => finite(a) && finite(b),
            kurbo::PathEl::CurveTo(a, b, c) => finite(a) && finite(b) && finite(c),
            kurbo::PathEl::ClosePath => true,
        };
        if !ok {
            return Err("path has a non-finite coordinate".to_string());
        }
    }
    Ok(())
}

/// An item that was skipped, and why.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ExportIssue {
    /// Index of the item in the page's item list.
    pub item: usize,
    /// Human readable reason.
    pub reason: String,
}
