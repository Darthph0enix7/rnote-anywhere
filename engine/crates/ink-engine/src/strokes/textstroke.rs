// Imports
use super::Content;
use ink_compose::color;
use ink_compose::ext::{AabbExt, Affine2Ext};
use ink_compose::scene::Scene;
use ink_compose::shapes::Shapeable;
use ink_compose::transform::Transformable;
use ink_compose::{Color, Transform};
use itertools::Itertools;
use kurbo::Shape;
use p2d::bounding_volume::Aabb;
use piet::RenderContext;
use serde::{Deserialize, Serialize};
use std::ops::Range;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use unicode_segmentation::{GraphemeCursor, UnicodeSegmentation};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename = "font_style")]
pub enum FontStyle {
    #[serde(rename = "regular")]
    Regular,
    #[serde(rename = "italic")]
    Italic,
}

impl Default for FontStyle {
    fn default() -> Self {
        Self::Regular
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename = "text_style")]
pub enum TextAlignment {
    #[serde(rename = "start")]
    Start,
    #[serde(rename = "center")]
    Center,
    #[serde(rename = "end")]
    End,
    #[serde(rename = "fill")]
    Fill,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename = "text_attribute")]
pub enum TextAttribute {
    /// The font family.
    #[serde(rename = "font_family")]
    FontFamily(String),
    /// The font size, in points.
    #[serde(rename = "font_size")]
    FontSize(f64),
    /// The font weight.
    #[serde(rename = "font_weight")]
    FontWeight(u16),
    /// The foreground color of the text.
    #[serde(rename = "text_color")]
    TextColor(Color),
    /// The font style.
    #[serde(rename = "font_style")]
    Style(FontStyle),
    /// Underline.
    #[serde(rename = "underline")]
    Underline(bool),
    /// Strikethrough.
    #[serde(rename = "strikethrough")]
    Strikethrough(bool),
}

impl TextAttribute {
    fn same_variant(&self, other: &TextAttribute) -> bool {
        match (self, other) {
            (TextAttribute::FontFamily(_), TextAttribute::FontFamily(_))
            | (TextAttribute::FontSize(_), TextAttribute::FontSize(_))
            | (TextAttribute::FontWeight(_), TextAttribute::FontWeight(_))
            | (TextAttribute::TextColor(_), TextAttribute::TextColor(_))
            | (TextAttribute::Style(_), TextAttribute::Style(_))
            | (TextAttribute::Underline(_), TextAttribute::Underline(_))
            | (TextAttribute::Strikethrough(_), TextAttribute::Strikethrough(_)) => true,
            (_, _) => false,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename = "ranged_text_attribute")]
pub struct RangedTextAttribute {
    #[serde(rename = "range")]
    pub range: Range<usize>,
    #[serde(rename = "attribute")]
    pub attribute: TextAttribute,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(default, rename = "text_style")]
pub struct TextStyle {
    #[serde(rename = "font_family")]
    pub font_family: String,
    #[serde(rename = "font_size")]
    pub font_size: f64,
    #[serde(rename = "font_weight")]
    pub font_weight: u16,
    #[serde(rename = "font_style")]
    pub font_style: FontStyle,
    #[serde(rename = "color")]
    pub color: Color,
    #[serde(rename = "max_width")]
    max_width: Option<f64>,
    #[serde(rename = "alignment")]
    pub alignment: TextAlignment,

    #[serde(rename = "ranged_text_attributes")]
    pub ranged_text_attributes: Vec<RangedTextAttribute>,
}

impl Default for TextStyle {
    fn default() -> Self {
        Self {
            font_family: String::from(Self::FONT_FAMILY_DEFAULT),
            font_size: Self::FONT_SIZE_DEFAULT,
            font_weight: Self::FONT_WEIGHT_DEFAULT,
            font_style: FontStyle::default(),
            color: Self::FONT_COLOR_DEFAULT,
            max_width: None,
            alignment: TextAlignment::Start,
            ranged_text_attributes: vec![],
        }
    }
}

impl TextStyle {
    pub const FONT_FAMILY_DEFAULT: &'static str = "serif";
    pub const FONT_SIZE_DEFAULT: f64 = 32.0;
    pub const FONT_SIZE_MIN: f64 = 1.0;
    pub const FONT_SIZE_MAX: f64 = 512.0;
    pub const FONT_WEIGHT_DEFAULT: u16 = 500;
    pub const FONT_COLOR_DEFAULT: Color = Color::BLACK;

    /// Use the attribute for the whole text. Lines can only be added to a part of the text.
    pub fn apply(&mut self, attribute: &TextAttribute) {
        match attribute {
            TextAttribute::FontFamily(v) => self.font_family = v.clone(),
            TextAttribute::FontSize(v) => {
                self.font_size = v.clamp(Self::FONT_SIZE_MIN, Self::FONT_SIZE_MAX);
            }
            TextAttribute::FontWeight(v) => self.font_weight = *v,
            TextAttribute::TextColor(v) => self.color = *v,
            TextAttribute::Style(v) => self.font_style = *v,
            TextAttribute::Underline(_) | TextAttribute::Strikethrough(_) => {}
        }
    }

    pub fn max_width(&self) -> Option<f64> {
        self.max_width
    }

    pub fn set_max_width(&mut self, max_width: Option<f64>) {
        self.max_width = max_width.map(|w| w.max(0.));
    }
}

/// The latest layout. Checked against text, style and fonts before it is used, so it can not be
/// outdated.
#[derive(Default)]
struct LayoutCache(Mutex<Option<CachedLayout>>);

#[derive(Clone)]
struct CachedLayout {
    fonts: u64,
    text: String,
    style: TextStyle,
    layout: Arc<ink_text::Layout>,
}

impl LayoutCache {
    fn lock(&self) -> MutexGuard<'_, Option<CachedLayout>> {
        self.0.lock().unwrap_or_else(PoisonError::into_inner)
    }
}

impl Clone for LayoutCache {
    fn clone(&self) -> Self {
        Self(Mutex::new(self.lock().clone()))
    }
}

impl std::fmt::Debug for LayoutCache {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("LayoutCache")
    }
}

fn to_rgba8(color: Color) -> ink_text::Rgba8 {
    let byte = |v: f64| (v.clamp(0.0, 1.0) * 255.0).round() as u8;
    ink_text::Rgba8::new(byte(color.r), byte(color.g), byte(color.b), byte(color.a))
}

impl TextStyle {
    fn build_layout(&self, text: &str) -> ink_text::Layout {
        use ink_text::{RangedAttr, TextAlign, TextAttr};
        let alignment = match self.alignment {
            TextAlignment::Start => TextAlign::Start,
            TextAlignment::Center => TextAlign::Center,
            TextAlignment::End => TextAlign::End,
            TextAlignment::Fill => TextAlign::Fill,
        };
        let style = ink_text::TextStyle {
            font_family: self.font_family.clone(),
            font_size: self.font_size,
            font_weight: self.font_weight,
            italic: self.font_style == FontStyle::Italic,
            color: to_rgba8(self.color),
            max_width: self.max_width,
            alignment,
        };
        // In the order upstream applies them
        let ranged: Vec<RangedAttr> = (self.ranged_text_attributes.iter())
            .sorted_by_key(|attr| attr.range.start)
            .map(|attr| RangedAttr {
                range: attr.range.clone(),
                attr: match &attr.attribute {
                    TextAttribute::FontFamily(v) => TextAttr::Family(v.clone()),
                    TextAttribute::FontSize(v) => TextAttr::Size(*v),
                    TextAttribute::FontWeight(v) => TextAttr::Weight(*v),
                    TextAttribute::TextColor(v) => TextAttr::Color(to_rgba8(*v)),
                    TextAttribute::Style(v) => TextAttr::Italic(*v == FontStyle::Italic),
                    TextAttribute::Underline(v) => TextAttr::Underline(*v),
                    TextAttribute::Strikethrough(v) => TextAttr::Strikethrough(*v),
                },
            })
            .collect();
        ink_text::layout(
            &mut crate::fonts::lock(),
            text,
            &style,
            &ranged,
            self.max_width,
            alignment,
        )
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default, rename = "textstroke")]
pub struct TextStroke {
    #[serde(rename = "text")]
    pub text: String,
    /// The transformation.
    ///
    /// The translation part Is the position of the upper left corner
    #[serde(rename = "transform")]
    pub transform: Transform,
    #[serde(rename = "text_style")]
    pub text_style: TextStyle,
    #[serde(skip)]
    layout: LayoutCache,
}

impl Default for TextStroke {
    fn default() -> Self {
        Self {
            text: String::default(),
            transform: Transform::default(),
            text_style: TextStyle::default(),
            layout: LayoutCache::default(),
        }
    }
}

impl Transformable for TextStroke {
    fn translate(&mut self, offset: na::Vector2<f64>) {
        self.transform.append_translation_mut(offset);
    }

    fn rotate(&mut self, angle: f64, center: na::Point2<f64>) {
        self.transform.append_rotation_wrt_point_mut(angle, center);
    }

    fn scale(&mut self, scale: na::Vector2<f64>) {
        self.transform.append_scale_mut(scale);
    }
}

impl Shapeable for TextStroke {
    fn bounds(&self) -> Aabb {
        self.transform.transform_aabb(Aabb::new(
            na::point![0.0, 0.0],
            self.untransformed_size().into(),
        ))
    }

    fn hitboxes(&self) -> Vec<Aabb> {
        let rects = self.layout().selection_rects(0..self.text.len());
        if rects.is_empty() {
            return vec![self.bounds()];
        }
        rects
            .into_iter()
            .map(|r| {
                let rect = Aabb::new_positive(na::point![r.x0, r.y0], na::point![r.x1, r.y1]);
                self.transform.transform_aabb(rect)
            })
            .collect()
    }

    fn outline_path(&self) -> kurbo::BezPath {
        self.bounds().to_kurbo_rect().to_path(0.25)
    }
}

impl Content for TextStroke {}

impl TextStroke {
    pub fn new(text: String, upper_left_pos: na::Vector2<f64>, text_style: TextStyle) -> Self {
        Self {
            text,
            transform: Transform::new_w_isometry(na::Isometry2::new(upper_left_pos, 0.0)),
            text_style,
            layout: LayoutCache::default(),
        }
    }

    pub fn get_text_slice_for_range(&self, range: Range<usize>) -> &str {
        &self.text[range]
    }

    fn layout(&self) -> Arc<ink_text::Layout> {
        let fonts = crate::fonts::generation();
        let mut cache = self.layout.lock();
        if let Some(c) = cache.as_ref()
            && c.fonts == fonts
            && c.text == self.text
            && c.style == self.text_style
        {
            return Arc::clone(&c.layout);
        }
        let layout = Arc::new(self.text_style.build_layout(&self.text));
        *cache = Some(CachedLayout {
            fonts,
            text: self.text.clone(),
            style: self.text_style.clone(),
            layout: Arc::clone(&layout),
        });
        layout
    }

    fn untransformed_size(&self) -> na::Vector2<f64> {
        let (width, height) = self.layout().size();
        na::vector![width, height].sup(&na::vector![1.0, 1.0])
    }

    pub fn draw(&self, scene: &mut Scene) {
        let _ = scene.save();
        scene.transform(self.transform.affine.to_kurbo());
        self.layout().draw(scene);
        let _ = scene.restore();
    }

    /// Where the cursor is shown for the given position in the text, from top to bottom.
    pub fn cursor_line(&self, index: usize) -> Option<kurbo::Line> {
        let layout = self.layout();
        let line = layout.lines().get(line_index(&layout, index))?;
        let x = layout.caret_at(index).x;
        let cursor = kurbo::Line::new((x, line.y), (x, line.y + line.height));
        Some(self.transform.affine.to_kurbo() * cursor)
    }

    /// Draw the cursor at the given position in the text.
    pub fn draw_cursor(&self, scene: &mut Scene, index: usize, total_zoom: f64) {
        const CURSOR_COLOR: piet::Color = color::GNOME_DARKS[2];
        const CURSOR_OUTLINE_COLOR: piet::Color = color::GNOME_BRIGHTS[0];
        let width = 2.0 / total_zoom;
        if let Some(cursor) = self.cursor_line(index) {
            scene.stroke(cursor, &CURSOR_OUTLINE_COLOR, width);
            scene.stroke(cursor, &CURSOR_COLOR, width * 0.8);
        }
    }

    pub fn draw_text_selection(&self, scene: &mut Scene, range: Range<usize>, total_zoom: f64) {
        const OUTLINE_COLOR: piet::Color = color::GNOME_BLUES[2];
        const FILL_COLOR: piet::Color = color::GNOME_BLUES[1].with_a8(25);
        for r in self.layout().selection_rects(range) {
            let outline = self.transform.affine.to_kurbo()
                * kurbo::Rect::new(r.x0, r.y0, r.x1, r.y1).to_path(0.5);
            scene.fill(&outline, &FILL_COLOR);
            scene.stroke(&outline, &OUTLINE_COLOR, 1.5 / total_zoom);
        }
    }

    /// Get a cursor matching best for the given coordinate in the document.
    pub fn get_cursor_for_global_coord(
        &self,
        coord: na::Vector2<f64>,
    ) -> anyhow::Result<GraphemeCursor> {
        let inverse = (self.transform.affine.try_inverse())
            .ok_or_else(|| anyhow::anyhow!("the text is scaled to nothing"))?;
        let p = inverse.transform_point(&coord.into());
        let index = self.layout().hit_test(ink_text::Point { x: p[0], y: p[1] });
        Ok(GraphemeCursor::new(index, self.text.len(), true))
    }

    pub fn move_cursor_line_start(&self, cursor: &mut GraphemeCursor) {
        let layout = self.layout();
        if let Some(line) = layout.lines().get(line_index(&layout, cursor.cur_cursor())) {
            cursor.set_cursor(line.start);
        }
    }

    pub fn move_cursor_line_end(&self, cursor: &mut GraphemeCursor) {
        let layout = self.layout();
        let index = line_index(&layout, cursor.cur_cursor());
        let Some(line) = layout.lines().get(index) else {
            return;
        };
        let content = &self.text[line.start..line.end];
        let without_newline = content.trim_end_matches(['\n', '\r']);
        cursor.set_cursor(line.start + without_newline.len());
        // The end of a wrapped line is also the start of the next one, where the cursor would be
        // shown. Stay in front of the space at which the line was wrapped.
        let wrapped = without_newline.len() == content.len() && index + 1 < layout.lines().len();
        if wrapped && !content.is_empty() {
            self.move_cursor_back(cursor);
        }
    }

    pub fn move_cursor_line_down(&self, cursor: &mut GraphemeCursor) {
        self.move_cursor_lines(cursor, 1);
    }

    pub fn move_cursor_line_up(&self, cursor: &mut GraphemeCursor) {
        self.move_cursor_lines(cursor, -1);
    }

    fn move_cursor_lines(&self, cursor: &mut GraphemeCursor, offset: isize) {
        let layout = self.layout();
        let line = line_index(&layout, cursor.cur_cursor()).checked_add_signed(offset);
        if let Some(line) = line.and_then(|i| layout.lines().get(i)) {
            let x = layout.caret_at(cursor.cur_cursor()).x;
            let y = line.y + line.height * 0.5;
            cursor.set_cursor(layout.hit_test(ink_text::Point { x, y }));
        }
    }

    /// Replace a part of the text. Attributes keep applying to the same text.
    fn replace_range(&mut self, range: Range<usize>, text: &str) {
        self.text.replace_range(range.clone(), text);
        let shift = |pos: usize| pos - range.len() + text.len();
        self.text_style.ranged_text_attributes.retain_mut(|attr| {
            if attr.range.start >= range.end && attr.range.start > range.start {
                attr.range.start = shift(attr.range.start);
            } else if attr.range.start > range.start {
                attr.range.start = range.start + text.len();
            }
            if attr.range.end >= range.end && attr.range.end > range.start {
                attr.range.end = shift(attr.range.end);
            } else if attr.range.end > range.start {
                attr.range.end = range.start;
            }
            attr.range.start < attr.range.end
        });
    }

    pub fn insert_text_after_cursor(&mut self, text: &str, cursor: &mut GraphemeCursor) {
        let pos = cursor.cur_cursor();
        self.replace_range(pos..pos, text);
        *cursor = GraphemeCursor::new(pos + text.len(), self.text.len(), true);
    }

    /// Remove everything between the cursor and the position the movement leads to.
    fn remove_until(
        &mut self,
        cursor: &mut GraphemeCursor,
        movement: impl Fn(&Self, &mut GraphemeCursor),
    ) {
        let mut target = cursor.clone();
        movement(self, &mut target);
        let range = crate::utils::positive_range(cursor.cur_cursor(), target.cur_cursor());
        self.replace_range(range.clone(), "");
        *cursor = GraphemeCursor::new(range.start, self.text.len(), true);
    }

    pub fn remove_grapheme_before_cursor(&mut self, cursor: &mut GraphemeCursor) {
        self.remove_until(cursor, Self::move_cursor_back);
    }

    pub fn remove_grapheme_after_cursor(&mut self, cursor: &mut GraphemeCursor) {
        self.remove_until(cursor, Self::move_cursor_forward);
    }

    pub fn remove_word_before_cursor(&mut self, cursor: &mut GraphemeCursor) {
        self.remove_until(cursor, Self::move_cursor_word_back);
    }

    pub fn remove_word_after_cursor(&mut self, cursor: &mut GraphemeCursor) {
        self.remove_until(cursor, Self::move_cursor_word_forward);
    }

    pub fn replace_text_between_selection_cursors(
        &mut self,
        cursor: &mut GraphemeCursor,
        selection_cursor: &mut GraphemeCursor,
        replace_text: &str,
    ) {
        let range =
            crate::utils::positive_range(cursor.cur_cursor(), selection_cursor.cur_cursor());
        self.replace_range(range.clone(), replace_text);
        let end = range.start + replace_text.len();
        *cursor = GraphemeCursor::new(end, self.text.len(), true);
        *selection_cursor = cursor.clone();
    }

    /// Remove all attributes in the given range.
    pub fn remove_attrs_for_range(&mut self, range: Range<usize>) {
        // partition into attrs that intersect the range, and those who don't and will be retained
        let (intersecting_attrs, mut retained_attrs) = get_intersecting_attrs_for_range(
            &range,
            self.text_style.ranged_text_attributes.clone(),
        );

        // Truncate and filter the ranges of intersecting attrs
        let truncated_attrs = remove_intersecting_attrs_in_range(&range, intersecting_attrs);

        // Set the updated attributes
        self.text_style.ranged_text_attributes = {
            retained_attrs.extend(truncated_attrs);
            retained_attrs
        };
    }

    /// Replace the attribute of the same type in the given range.
    pub fn replace_attr_for_range(&mut self, range: Range<usize>, text_attribute: TextAttribute) {
        let (intersecting_attrs, mut retained_attrs) = get_intersecting_attrs_for_range(
            &range,
            self.text_style.ranged_text_attributes.clone(),
        );
        let (same_variant, other_variants) = intersecting_attrs
            .into_iter()
            .partition(|attr: &RangedTextAttribute| attr.attribute.same_variant(&text_attribute));
        let truncated_attrs = remove_intersecting_attrs_in_range(&range, same_variant);
        // Attributes of other kinds are not affected
        retained_attrs.extend(other_variants);
        self.text_style.ranged_text_attributes = {
            retained_attrs.extend(truncated_attrs);
            retained_attrs.push(RangedTextAttribute {
                range,
                attribute: text_attribute,
            });
            retained_attrs
        };
    }

    pub fn toggle_attrs_for_range(&mut self, range: Range<usize>, text_attribute: TextAttribute) {
        let (matching_attributes, mut non_matching_attrs) = self
            .text_style
            .ranged_text_attributes
            .clone()
            .into_iter()
            .partition(|attr| attr.attribute.same_variant(&text_attribute));

        let (intersecting_attrs, retained_attrs) =
            get_intersecting_attrs_for_range(&range, matching_attributes);

        let toggled_attribute = intersecting_attrs
            .clone()
            .into_iter()
            .sorted_by(|a, b| (a.range.end - a.range.start).cmp(&(b.range.end - b.range.start)))
            // Filter out any that became empty or are contained in the given range
            .collect::<Vec<RangedTextAttribute>>()
            .first()
            .map(|attr| match &attr.attribute {
                TextAttribute::Strikethrough(strike) => Some(TextAttribute::Strikethrough(!strike)),
                TextAttribute::Underline(underline) => Some(TextAttribute::Underline(!underline)),
                TextAttribute::Style(FontStyle::Regular) => {
                    Some(TextAttribute::Style(FontStyle::Italic))
                }
                TextAttribute::Style(FontStyle::Italic) => {
                    Some(TextAttribute::Style(FontStyle::Regular))
                }
                TextAttribute::FontWeight(_bold_weight) => None,
                _ => Some(text_attribute.clone()),
            })
            .unwrap_or_else(|| Some(text_attribute.clone()));

        let truncated_attrs = remove_intersecting_attrs_in_range(&range, intersecting_attrs);

        non_matching_attrs.extend(retained_attrs);
        non_matching_attrs.extend(truncated_attrs);
        if let Some(attribute) = toggled_attribute {
            non_matching_attrs.push(RangedTextAttribute { attribute, range });
        }

        self.text_style.ranged_text_attributes = non_matching_attrs;
    }

    pub fn update_selection_entire_text(
        &self,
        cursor: &mut GraphemeCursor,
        selection_cursor: &mut GraphemeCursor,
    ) {
        cursor.set_cursor(self.text.len());
        selection_cursor.set_cursor(0);
    }

    fn get_prev_word_start_index(&self, current_char_index: usize) -> usize {
        for (start_index, _) in self.text.unicode_word_indices().rev() {
            if start_index < current_char_index {
                return start_index;
            }
        }

        current_char_index
    }

    fn get_prev_word_boundary_index(&self, current_char_index: usize) -> usize {
        for (start_index, word) in self.text.unicode_word_indices().rev() {
            let end_index = start_index + word.len();

            if end_index < current_char_index {
                return end_index;
            }

            if start_index < current_char_index {
                return start_index;
            }
        }

        current_char_index
    }

    fn get_next_word_end_index(&self, current_char_index: usize) -> usize {
        for (start_index, word) in self.text.unicode_word_indices() {
            let end_index = start_index + word.len();

            if end_index > current_char_index {
                return end_index;
            }
        }

        current_char_index
    }

    fn get_next_word_boundary_index(&self, current_char_index: usize) -> usize {
        for (start_index, word) in self.text.unicode_word_indices() {
            if start_index >= current_char_index {
                return start_index;
            }

            let end_index = start_index + word.len();

            if end_index >= current_char_index {
                return end_index;
            }
        }

        current_char_index
    }

    pub fn move_cursor_back(&self, cursor: &mut GraphemeCursor) {
        // Can't fail, we are providing the entire text
        cursor.prev_boundary(&self.text, 0).unwrap();
    }

    pub fn move_cursor_forward(&self, cursor: &mut GraphemeCursor) {
        // Can't fail, we are providing the entire text
        cursor.next_boundary(&self.text, 0).unwrap();
    }

    pub fn move_cursor_word_back(&self, cursor: &mut GraphemeCursor) {
        cursor.set_cursor(self.get_prev_word_start_index(cursor.cur_cursor()));
    }

    pub fn move_cursor_word_boundary_back(&self, cursor: &mut GraphemeCursor) {
        cursor.set_cursor(self.get_prev_word_boundary_index(cursor.cur_cursor()));
    }

    pub fn move_cursor_word_forward(&self, cursor: &mut GraphemeCursor) {
        cursor.set_cursor(self.get_next_word_end_index(cursor.cur_cursor()));
    }

    pub fn move_cursor_word_boundary_forward(&self, cursor: &mut GraphemeCursor) {
        cursor.set_cursor(self.get_next_word_boundary_index(cursor.cur_cursor()));
    }

    pub fn move_cursor_text_start(&self, cursor: &mut GraphemeCursor) {
        cursor.set_cursor(0);
    }

    pub fn move_cursor_text_end(&self, cursor: &mut GraphemeCursor) {
        cursor.set_cursor(self.text.len());
    }
}

/// The line that contains the position. The start of a wrapped line belongs to that line.
fn line_index(layout: &ink_text::Layout, index: usize) -> usize {
    (layout.lines().iter().rposition(|line| line.start <= index)).unwrap_or(0)
}

fn get_intersecting_attrs_for_range(
    range: &Range<usize>,
    ranged_text_attributes: Vec<RangedTextAttribute>,
) -> (Vec<RangedTextAttribute>, Vec<RangedTextAttribute>) {
    ranged_text_attributes
        .into_iter()
        .partition(|attr| attr.range.end > range.start && attr.range.start < range.end)
}

fn remove_intersecting_attrs_in_range(
    range: &Range<usize>,
    intersecting_attrs: Vec<RangedTextAttribute>,
) -> Vec<RangedTextAttribute> {
    intersecting_attrs
        .into_iter()
        .flat_map(|mut attr| {
            if attr.range.start <= range.start && attr.range.end >= range.end {
                // if the attribute completely contains the given range, split it
                let mut first_split_attr = attr.clone();
                first_split_attr.range.end = range.start;
                let mut second_split_attr = attr;
                second_split_attr.range.start = range.end;

                vec![first_split_attr, second_split_attr]
            } else if attr.range.start <= range.start && attr.range.end > range.start {
                // overlapping from the left, so truncate the end
                attr.range.end = range.start;
                vec![attr]
            } else if attr.range.end >= range.end && attr.range.start < range.end {
                // overlapping from the right, so truncate the start
                attr.range.start = range.end;
                vec![attr]
            } else {
                // Else the attribute is in the range, so we discard it
                vec![]
            }
        })
        // Filter out any that became empty or are contained in the given range
        .filter(|attr| !attr.range.is_empty())
        .collect::<Vec<RangedTextAttribute>>()
}
