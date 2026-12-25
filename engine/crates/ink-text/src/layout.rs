//! Text layout: builds lines, measures them, and answers position queries.

use crate::color::Rgba8;
use crate::fonts::FontDb;
use parley::{
    Alignment, AlignmentOptions, BaseDirection, FontFamily, FontWeight, LineHeight, OverflowWrap,
    StyleProperty, WordBreak,
};
use std::borrow::Cow;
use unicode_segmentation::UnicodeSegmentation;

/// Text alignment.
///
/// `Start`, `Center` and `End` map to Pango's `Alignment::Left`, `Center` and `Right`, which are
/// absolute left/right as upstream uses them (`crates/rnote-engine/src/strokes/textstroke.rs:249`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub enum TextAlign {
    /// Left edge.
    #[default]
    Start,
    /// Centred in the layout width.
    Center,
    /// Right edge.
    End,
    /// Justified: spaces stretch on all lines except the last of each paragraph.
    Fill,
}

impl TextAlign {
    pub(crate) fn to_parley(self) -> Alignment {
        match self {
            Self::Start => Alignment::Left,
            Self::Center => Alignment::Center,
            Self::End => Alignment::Right,
            Self::Fill => Alignment::Justify,
        }
    }
}

/// The base style of a text layout. Mirrors upstream `TextStyle`
/// (`crates/rnote-engine/src/strokes/textstroke.rs:92-108`).
#[derive(Debug, Clone, PartialEq)]
pub struct TextStyle {
    /// Font family name; a comma separated list is allowed. Unknown names fall back.
    pub font_family: String,
    /// Font size in points (layout units).
    pub font_size: f64,
    /// Weight, 100 to 1000. Upstream default is 500.
    pub font_weight: u16,
    /// Italic.
    pub italic: bool,
    /// Colour.
    pub color: Rgba8,
    /// Width to wrap at. `None` means one line per paragraph.
    pub max_width: Option<f64>,
    /// Horizontal alignment.
    pub alignment: TextAlign,
}

impl Default for TextStyle {
    fn default() -> Self {
        // Upstream constants: crates/rnote-engine/src/strokes/textstroke.rs:219-225.
        Self {
            font_family: "serif".into(),
            font_size: 32.0,
            font_weight: 500,
            italic: false,
            color: Rgba8::BLACK,
            max_width: None,
            alignment: TextAlign::Start,
        }
    }
}

/// A ranged attribute, applied to a UTF-8 byte range of the text.
#[derive(Debug, Clone, PartialEq)]
pub enum TextAttr {
    /// Font family for the range.
    Family(String),
    /// Font size in points.
    Size(f64),
    /// Weight, 100 to 1000.
    Weight(u16),
    /// Italic.
    Italic(bool),
    /// Colour.
    Color(Rgba8),
    /// Underline.
    Underline(bool),
    /// Strikethrough.
    Strikethrough(bool),
}

/// A ranged attribute over a byte range.
#[derive(Debug, Clone, PartialEq)]
pub struct RangedAttr {
    /// Range of bytes, `start..end`. Clamped to the text and to character boundaries.
    pub range: core::ops::Range<usize>,
    /// The attribute.
    pub attr: TextAttr,
}

/// A line of a layout.
#[derive(Debug, Clone, PartialEq)]
pub struct LineMetric {
    /// Start byte of the line.
    pub start: usize,
    /// End byte of the line (exclusive), including trailing whitespace and the newline where
    /// present.
    pub end: usize,
    /// Top of the line box, relative to the top of the layout.
    pub y: f64,
    /// Distance from the top of the line box to the baseline.
    pub baseline: f64,
    /// Height of the line box.
    pub height: f64,
    /// Width of the line content without hanging trailing whitespace.
    pub width: f64,
}

/// A point in layout coordinates (pixels, origin at the top-left of the layout).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Point {
    /// X.
    pub x: f64,
    /// Y.
    pub y: f64,
}

/// A rectangle in layout coordinates.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Rect {
    /// Left.
    pub x0: f64,
    /// Top.
    pub y0: f64,
    /// Right.
    pub x1: f64,
    /// Bottom.
    pub y1: f64,
}

impl Rect {
    /// Width.
    pub fn width(&self) -> f64 {
        self.x1 - self.x0
    }
    /// Height.
    pub fn height(&self) -> f64 {
        self.y1 - self.y0
    }
}

/// Caret geometry at a byte offset.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Caret {
    /// X of the caret.
    pub x: f64,
    /// Top of the line box.
    pub y: f64,
    /// Line height.
    pub height: f64,
    /// Absolute baseline y (top of the line plus the baseline offset).
    pub baseline: f64,
    /// The snapped byte offset.
    pub byte: usize,
}

/// The brush of a layout: a colour.
pub(crate) type Brush = Rgba8;

/// One grapheme cluster placed on a line.
#[derive(Debug, Clone, Copy)]
pub(crate) struct ClusterBox {
    pub start: usize,
    pub end: usize,
    pub x0: f64,
    pub x1: f64,
    pub rtl: bool,
}

/// A laid-out text kept by the caller.
///
/// Holds the source text and the result of shaping, line breaking and alignment. Layout
/// queries (hit tests, carets, selection) use the snapped grapheme boundaries of the text.
pub struct Layout {
    text: String,
    inner: parley::Layout<Brush>,
    lines: Vec<LineMetric>,
    width: f64,
    height: f64,
    align: TextAlign,
    /// Per line, the clusters with their x extents in logical order.
    clusters: Vec<Vec<ClusterBox>>,
}

impl core::fmt::Debug for Layout {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        f.debug_struct("Layout")
            .field("width", &self.width)
            .field("height", &self.height)
            .field("lines", &self.lines.len())
            .field("text_len", &self.text.len())
            .finish()
    }
}

impl Layout {
    /// The source text.
    pub fn text(&self) -> &str {
        &self.text
    }

    /// The size of the layout: the width of the widest line (or the max width when aligned)
    /// and the total height. Empty text has the height of one line.
    pub fn size(&self) -> (f64, f64) {
        (self.width, self.height)
    }

    /// The lines.
    pub fn lines(&self) -> &[LineMetric] {
        &self.lines
    }

    /// The alignment the layout was built with.
    pub fn alignment(&self) -> TextAlign {
        self.align
    }

    /// The grapheme boundary byte offsets of the text, always starting with 0 and ending with
    /// the text length.
    pub fn grapheme_boundaries(&self) -> Vec<usize> {
        grapheme_boundaries(&self.text)
    }

    /// The nearest grapheme boundary at or before `byte` (the text length beyond the text).
    pub fn snap_to_grapheme(&self, byte: usize) -> usize {
        let byte = byte.min(self.text.len());
        let mut last = 0;
        for (i, _) in self.text.grapheme_indices(true) {
            if i > byte {
                break;
            }
            last = i;
        }
        if byte == self.text.len() { self.text.len() } else { last }
    }

    /// The byte offset of the caret nearest to a point: a grapheme boundary.
    ///
    /// A point right of a line resolves to its end, left of it to its start; points below the
    /// layout resolve on the last line, above on the first. Always returns a grapheme boundary.
    pub fn hit_test(&self, point: Point) -> usize {
        let li = self.line_index_for_y(point.y);
        let line = &self.lines[li];
        let cl = &self.clusters[li];
        if cl.is_empty() {
            return line.start;
        }
        // The nearest boundary to the point; on a tie (a zero-width cluster such as a newline,
        // or the point exactly between two boundaries) the boundary further along the text in
        // the line's direction wins: the one after a newline at the end of a wrapped line.
        let ltr = cl.first().map(|c| !c.rtl).unwrap_or(true);
        let mut best: Option<(f64, usize)> = None;
        // A line's trailing newline (a zero-width cluster) does not offer the boundary after
        // it: that boundary sits at the start of the next line.
        let ends_with_newline = self.text.as_bytes().get(line.end.wrapping_sub(1)) == Some(&b'\n');
        for c in cl {
            // In LTR text the start boundary is the left edge, in RTL the right edge.
            let (left_b, right_b) = if c.rtl { (c.end, c.start) } else { (c.start, c.end) };
            let mut candidates = vec![(c.x0, left_b)];
            if !(ends_with_newline && c.end == line.end && c.start < c.end) || c.x1 > c.x0 + 1e-6 {
                candidates.push((c.x1, right_b));
            }
            for (x, b) in candidates {
                let d = (point.x - x).abs();
                let better = match best {
                    None => true,
                    Some((bd, bb)) => {
                        d < bd - 1e-6
                            || ((d - bd).abs() <= 1e-6 && if ltr { b > bb } else { b < bb })
                    }
                };
                if better {
                    best = Some((d, b));
                }
            }
        }
        let b = best.map(|(_, b)| b).unwrap_or(line.start);
        self.snap_to_grapheme(b)
    }

    fn line_index_for_y(&self, y: f64) -> usize {
        let mut idx = 0;
        for (i, l) in self.lines.iter().enumerate() {
            if y >= l.y {
                idx = i;
            } else {
                break;
            }
        }
        idx
    }

    /// The line index that owns a byte offset.
    fn line_for_byte(&self, byte: usize) -> usize {
        for (i, l) in self.lines.iter().enumerate() {
            if byte < l.end {
                return i;
            }
            if byte == l.end {
                // A byte where the next line starts belongs to the next line: the boundary at a
                // soft wrap, and the end of the newline that ends this line.
                if let Some(next) = self.lines.get(i + 1) {
                    if next.start == byte {
                        return i + 1;
                    }
                }
                return i;
            }
        }
        self.lines.len() - 1
    }

    /// The x position of the caret at a grapheme boundary, or `None` when the boundary is not
    /// represented on any line.
    /// The x of the caret at `byte` on a given line, or `None` when the boundary is not on
    /// that line. A byte at a soft wrap is the end of one line and the start of the next; the
    /// caller picks the line.
    fn x_for_boundary_in_line(&self, li: usize, byte: usize) -> Option<f64> {
        let cl = self.clusters.get(li)?;
        let line = &self.lines[li];
        if cl.is_empty() {
            return if byte == line.start || byte == line.end {
                Some(self.empty_line_x(li))
            } else {
                None
            };
        }
        for c in cl {
            if c.start == byte {
                return Some(if c.rtl { c.x1 } else { c.x0 });
            }
            if c.end == byte && !cl.iter().any(|o| o.start == byte) {
                return Some(if c.rtl { c.x0 } else { c.x1 });
            }
        }
        None
    }

    /// X of the caret on a line with no clusters: the line offset set by alignment.
    fn empty_line_x(&self, line_idx: usize) -> f64 {
        self.inner
            .get(line_idx)
            .map(|l| l.metrics().offset as f64)
            .unwrap_or(0.0)
    }

    /// The caret position before the grapheme starting at `byte` (snapped to a grapheme
    /// boundary). The point is on the baseline.
    pub fn point_at(&self, byte: usize) -> Point {
        let byte = self.snap_to_grapheme(byte);
        let li = self.line_for_byte(byte);
        let line = &self.lines[li];
        let x = self.x_for_boundary_in_line(li, byte).unwrap_or(self.empty_line_x(li));
        Point { x, y: line.y + line.baseline }
    }

    /// The full caret geometry at `byte` (snapped to a grapheme boundary).
    pub fn caret_at(&self, byte: usize) -> Caret {
        let byte = self.snap_to_grapheme(byte);
        let li = self.line_for_byte(byte);
        let line = &self.lines[li];
        let x = self.x_for_boundary_in_line(li, byte).unwrap_or(self.empty_line_x(li));
        Caret {
            x,
            y: line.y,
            height: line.height,
            baseline: line.y + line.baseline,
            byte,
        }
    }

    /// The byte range of the grapheme containing `byte`, as a boundary pair `(start, end)`.
    pub fn grapheme_range_at(&self, byte: usize) -> (usize, usize) {
        let start = self.snap_to_grapheme(byte);
        let end = self.next_grapheme_boundary(start);
        (start, end)
    }

    fn next_grapheme_boundary(&self, byte: usize) -> usize {
        for (i, _) in self.text.grapheme_indices(true) {
            if i > byte {
                return i;
            }
        }
        self.text.len()
    }

    /// Selection rectangles for a byte range, one per line it spans. Offsets are snapped to
    /// grapheme boundaries: the start to the grapheme containing it, the end to the boundary
    /// after the last selected grapheme.
    pub fn selection_rects(&self, range: core::ops::Range<usize>) -> Vec<Rect> {
        let mut rects = Vec::new();
        if range.start >= range.end || self.text.is_empty() {
            return rects;
        }
        let start = self.snap_to_grapheme(range.start.min(self.text.len()));
        let end = self.selection_end(range.end.min(self.text.len()));
        if start >= end {
            return rects;
        }
        for (li, line) in self.lines.iter().enumerate() {
            let a = start.max(line.start);
            let b = end.min(line.end);
            if a >= b {
                continue;
            }
            let mut x0 = f64::INFINITY;
            let mut x1 = f64::NEG_INFINITY;
            for c in &self.clusters[li] {
                if c.start < b && c.end > a {
                    x0 = x0.min(c.x0);
                    x1 = x1.max(c.x1);
                }
            }
            if !x0.is_finite() {
                continue;
            }
            rects.push(Rect { x0, y0: line.y, x1, y1: line.y + line.height });
        }
        rects
    }

    /// The end boundary of a selection: at a grapheme boundary, else the next boundary.
    fn selection_end(&self, byte: usize) -> usize {
        if byte >= self.text.len() {
            return self.text.len();
        }
        let s = self.snap_to_grapheme(byte);
        if s == byte { byte } else { self.next_grapheme_boundary(s) }
    }

    pub(crate) fn inner(&self) -> &parley::Layout<Brush> {
        &self.inner
    }
}

/// Grapheme boundary byte offsets of a text, starting with 0 and ending with its length.
pub fn grapheme_boundaries(text: &str) -> Vec<usize> {
    let mut out: Vec<usize> = text.grapheme_indices(true).map(|(i, _)| i).collect();
    if out.first() != Some(&0) {
        out.insert(0, 0);
    }
    if out.last() != Some(&text.len()) {
        out.push(text.len());
    }
    out
}

/// The fonts and style properties a layout needs, gathered once so the builder and the
/// fallback family list can be applied together.
fn build_parley(
    fdb: &mut FontDb,
    text: &str,
    style: &TextStyle,
    ranged: &[RangedAttr],
    max_width: Option<f64>,
    align: TextAlign,
) -> parley::Layout<Brush> {
    if !fdb.are_fallbacks_applied() {
        fdb.apply_default_generics();
    }
    // Phase 1: resolve family name lists and Pango line heights for every style segment while
    // the font context is not yet borrowed by the builder.
    let base_names = fdb.family_names_for(&style.font_family, text);
    let mut ranged_names: Vec<Vec<String>> = Vec::with_capacity(ranged.len());
    for r in ranged {
        if let TextAttr::Family(f) = &r.attr {
            ranged_names.push(fdb.family_names_for(f, text));
        } else {
            ranged_names.push(Vec::new());
        }
    }
    let segments = effective_segments(text, style, ranged);
    let mut segment_heights: Vec<(usize, usize, Option<f64>)> = Vec::new();
    for (a, b, fam, sz, w, it) in &segments {
        if *a >= text.len() || *a >= *b {
            continue;
        }
        let names = if fam == &style.font_family {
            base_names.clone()
        } else {
            fdb.family_names_for(fam, text)
        };
        let h = fdb.pango_line_height(&names, *sz, *w, *it);
        segment_heights.push((*a, *b, h));
    }
    let base_lh = fdb.pango_line_height(&base_names, style.font_size, style.font_weight, style.italic);

    // Phase 2: build.
    let mut lcx = parley::LayoutContext::<Brush>::new();
    let mut builder = lcx.ranged_builder(&mut fdb.fcx, text, 1.0, true);
    let base_family = family_list(&base_names);
    builder.push_default(StyleProperty::FontFamily(base_family));
    builder.push_default(StyleProperty::FontSize(style.font_size.max(0.0) as f32));
    builder.push_default(StyleProperty::FontWeight(FontWeight::new(
        style.font_weight as f32,
    )));
    builder.push_default(StyleProperty::FontStyle(if style.italic {
        parley::FontStyle::Italic
    } else {
        parley::FontStyle::Normal
    }));
    builder.push_default(StyleProperty::Brush(style.color));
    builder.push_default(StyleProperty::UnderlineBrush(Some(style.color)));
    builder.push_default(StyleProperty::StrikethroughBrush(Some(style.color)));
    builder.push_default(StyleProperty::Underline(false));
    builder.push_default(StyleProperty::Strikethrough(false));
    builder.push_default(StyleProperty::WordBreak(WordBreak::Normal));
    // Pango breaks overlong words with `WrapMode::WordChar` (the reference setting).
    builder.push_default(StyleProperty::OverflowWrap(OverflowWrap::BreakWord));
    builder.push_default(StyleProperty::LineBreak(parlance::LineBreak::Normal));
    // Whitespace stays as typed. Parley hangs whitespace before a forced break when it
    // overflows (CSS); Pango counts it in the width. `trailing_spaces_14` in the Pango
    // comparison shows the difference.
    builder.push_default(StyleProperty::WhiteSpaceCollapse(parley::WhiteSpaceCollapse::Preserve));
    builder.push_default(StyleProperty::LineHeight(match base_lh {
        Some(h) => LineHeight::Absolute(h as f32),
        None => LineHeight::NORMAL,
    }));

    for (r, names) in ranged.iter().zip(ranged_names.iter()) {
        let start = clamp_char_boundary(text, r.range.start.min(text.len()), true);
        let end = clamp_char_boundary(text, r.range.end.min(text.len()), false);
        if start >= end {
            continue;
        }
        let range = start..end;
        match &r.attr {
            TextAttr::Family(_) => {
                if !names.is_empty() {
                    builder.push(StyleProperty::FontFamily(family_list(names)), range);
                }
            }
            TextAttr::Size(s) => {
                builder.push(StyleProperty::FontSize((*s).max(0.0) as f32), range);
            }
            TextAttr::Weight(w) => {
                builder.push(StyleProperty::FontWeight(FontWeight::new(*w as f32)), range);
            }
            TextAttr::Italic(it) => {
                builder.push(
                    StyleProperty::FontStyle(if *it {
                        parley::FontStyle::Italic
                    } else {
                        parley::FontStyle::Normal
                    }),
                    range,
                );
            }
            TextAttr::Color(c) => {
                builder.push(StyleProperty::Brush(*c), range.clone());
                builder.push(StyleProperty::UnderlineBrush(Some(*c)), range.clone());
                builder.push(StyleProperty::StrikethroughBrush(Some(*c)), range);
            }
            TextAttr::Underline(on) => {
                builder.push(StyleProperty::Underline(*on), range);
            }
            TextAttr::Strikethrough(on) => {
                builder.push(StyleProperty::Strikethrough(*on), range);
            }
        }
    }
    // Line heights of the ranges whose font style differs from the base style.
    for (a, b, h) in &segment_heights {
        if let Some(h) = h {
            builder.push(
                StyleProperty::LineHeight(LineHeight::Absolute(*h as f32)),
                *a..(*b).min(text.len()),
            );
        }
    }
    builder.set_base_direction(BaseDirection::Auto);
    let mut layout = builder.build(text);
    layout.set_alignment(align.to_parley(), AlignmentOptions::default());
    layout.break_all_lines(max_width.map(|w| w as f32));
    layout
}

/// The effective font style (family, size, weight, italic) over byte ranges after applying the
/// ranged attributes in order (later ones win), split at every attribute boundary. Colour,
/// underline and strikethrough do not change the font and are ignored here.
fn effective_segments(
    text: &str,
    style: &TextStyle,
    ranged: &[RangedAttr],
) -> Vec<(usize, usize, String, f64, u16, bool)> {
    let mut segments: Vec<(usize, usize, String, f64, u16, bool)> = vec![(
        0,
        text.len(),
        style.font_family.clone(),
        style.font_size,
        style.font_weight,
        style.italic,
    )];
    for r in ranged {
        let start = clamp_char_boundary(text, r.range.start.min(text.len()), true);
        let end = clamp_char_boundary(text, r.range.end.min(text.len()), false);
        if start >= end {
            continue;
        }
        let (fam, sz, w, it) = match &r.attr {
            TextAttr::Family(f) => (Some(f.clone()), None, None, None),
            TextAttr::Size(s) => (None, Some(*s), None, None),
            TextAttr::Weight(w) => (None, None, Some(*w), None),
            TextAttr::Italic(i) => (None, None, None, Some(*i)),
            _ => continue,
        };
        let mut next: Vec<(usize, usize, String, f64, u16, bool)> = Vec::new();
        for seg in segments.drain(..) {
            if seg.1 <= start || seg.0 >= end {
                next.push(seg);
                continue;
            }
            if seg.0 < start {
                next.push((seg.0, start, seg.2.clone(), seg.3, seg.4, seg.5));
            }
            let a = seg.0.max(start);
            let b = seg.1.min(end);
            next.push((
                a,
                b,
                fam.clone().unwrap_or_else(|| seg.2.clone()),
                sz.unwrap_or(seg.3),
                w.unwrap_or(seg.4),
                it.unwrap_or(seg.5),
            ));
            if seg.1 > end {
                next.push((end, seg.1, seg.2.clone(), seg.3, seg.4, seg.5));
            }
        }
        segments = next;
    }
    segments
}

fn family_list(names: &[String]) -> FontFamily<'_> {
    FontFamily::List(Cow::Owned(
        names
            .iter()
            .map(|n| parley::FontFamilyName::Named(Cow::Borrowed(n.as_str())))
            .collect::<Vec<_>>(),
    ))
}


/// Lays out text with a base style, ranged attributes, a maximum width and alignment.
///
/// `ranged` ranges are clamped to the text and to character boundaries; attributes apply in the
/// order given, later ones winning per attribute where ranges overlap.
///
/// Empty text lays out as one line whose height is the style's line height.
pub fn layout(
    fdb: &mut FontDb,
    text: &str,
    style: &TextStyle,
    ranged: &[RangedAttr],
    max_width: Option<f64>,
    align: TextAlign,
) -> Layout {
    let width_limit = max_width.or(style.max_width).filter(|w| w.is_finite() && *w >= 0.0);
    let inner = build_parley(fdb, text, style, ranged, width_limit, align);

    let mut lines = Vec::with_capacity(inner.len());
    let mut clusters: Vec<Vec<ClusterBox>> = Vec::with_capacity(inner.len());
    for line in inner.lines() {
        let m = line.metrics();
        let tr = line.text_range();
        // Pango's baseline and height: each run's ascent/descent rounded up and summed. The
        // layout's line heights were set to this through `LineHeight::Absolute`, so parley's
        // line boxes already stack by it; only the baseline position within the line differs
        // where parley's rounding (nearest) is not Pango's (up).
        let mut ascent = 0.0f32;
        let mut descent = 0.0f32;
        for run in line.runs() {
            let fm = run.font_metrics();
            ascent = ascent.max(fm.ascent);
            descent = descent.max(fm.descent);
        }
        let (pango_ascent, pango_descent) = (ascent.ceil() as f64, descent.ceil() as f64);
        let y = m.block_min_coord as f64;
        let mut cl = Vec::new();
        // `Cluster::visual_offset` is already absolute along the line: the line's alignment
        // offset, its inline start and the run's offset, plus the clusters before it in the run.
        // For justified lines it includes the stretched spacing.
        for run in line.runs() {
            for c in run.clusters() {
                let tr = c.text_range();
                let x0 = c.visual_offset().map(|v| v as f64).unwrap_or(0.0);
                let adv = c.advance() as f64;
                cl.push(ClusterBox {
                    start: tr.start,
                    end: tr.end,
                    x0,
                    x1: x0 + adv,
                    rtl: c.is_rtl(),
                });
            }
        }
        cl.sort_by_key(|c| c.start);
        // Content width: the extent of the clusters without trailing whitespace that hangs at
        // the line end (parley, like CSS, hangs it). Pango counts it in its logical width.
        let content_end = trim_trailing_whitespace(text, tr.start, tr.end);
        let (mut x_min, mut x_max) = (f64::INFINITY, f64::NEG_INFINITY);
        for c in &cl {
            if c.start < content_end {
                x_min = x_min.min(c.x0);
                x_max = x_max.max(c.x1);
            }
        }
        let width = if x_min.is_finite() { x_max - x_min } else { 0.0 };
        lines.push(LineMetric {
            start: tr.start,
            end: tr.end,
            y,
            baseline: if ascent > 0.0 || descent > 0.0 { pango_ascent } else { m.baseline as f64 },
            height: if ascent > 0.0 || descent > 0.0 { pango_ascent + pango_descent } else { m.line_height as f64 },
            width,
        });
        clusters.push(cl);
    }

    let width = if inner.width().is_finite() { inner.width() as f64 } else { 0.0 };
    let height = inner.height() as f64;

    // A single line with no clusters (empty text, or text that shaped to nothing with no
    // fonts registered): its range is the whole text.
    if lines.len() == 1 && clusters[0].is_empty() {
        lines[0].start = 0;
        lines[0].end = text.len();
    }
    // Empty text: parley may produce no line at all (no runs to shape). Guarantee one line
    // with the base style's metrics.
    let height = if lines.is_empty() {
        let (h, baseline) = base_line_metrics(fdb, style);
        lines.push(LineMetric {
            start: 0,
            end: 0,
            y: 0.0,
            baseline,
            height: h,
            width: 0.0,
        });
        clusters.push(Vec::new());
        h
    } else if height > 0.0 {
        height
    } else {
        lines.iter().map(|l| l.height).sum()
    };

    Layout {
        text: text.to_string(),
        inner,
        lines,
        width,
        height,
        align,
        clusters,
    }
}

/// The line height and baseline offset of one line in the base style: the font's ascent,
/// descent and leading at the base size. Without any font, 0.8 and 0.2 of the size
/// (parley's default metrics).
fn base_line_metrics(fdb: &mut FontDb, style: &TextStyle) -> (f64, f64) {
    let names = fdb.family_names_for(&style.font_family, "");
    match fdb.line_metrics(&names, style.font_size, style.font_weight, style.italic) {
        Some((ascent, descent, _leading)) => (ascent.ceil() + descent.ceil(), ascent.ceil()),
        None => {
            let size = style.font_size.max(0.0);
            (size, size * 0.8)
        }
    }
}

/// The end of the line's content before trailing whitespace that hangs: the line end, stepped
/// back over spaces and tabs, and over the newline that ends the line.
fn trim_trailing_whitespace(text: &str, start: usize, end: usize) -> usize {
    let mut e = end;
    if text.as_bytes().get(e.wrapping_sub(1)) == Some(&b'\n') {
        e -= 1;
        if text.as_bytes().get(e.wrapping_sub(1)) == Some(&b'\r') {
            e -= 1;
        }
    }
    while e > start {
        let Some(c) = text[..e].chars().next_back() else { break };
        if c == ' ' || c == '\t' {
            e -= c.len_utf8();
        } else {
            break;
        }
    }
    e
}

fn clamp_char_boundary(text: &str, mut i: usize, down: bool) -> usize {
    i = i.min(text.len());
    if text.is_char_boundary(i) {
        return i;
    }
    if down {
        while i > 0 && !text.is_char_boundary(i) {
            i -= 1;
        }
    } else {
        while i < text.len() && !text.is_char_boundary(i) {
            i += 1;
        }
    }
    i
}

