// Imports
use super::Content;
use ink_compose::ext::AabbExt;
use ink_compose::shapes::Shapeable;
use ink_compose::transform::Transformable;
use ink_compose::{Color, Transform};
use itertools::Itertools;
use kurbo::Shape;
use p2d::bounding_volume::Aabb;
use serde::{Deserialize, Serialize};
use std::ops::Range;
use unicode_segmentation::{GraphemeCursor, UnicodeSegmentation};

#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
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

#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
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

#[derive(Debug, Clone, Serialize, Deserialize)]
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

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename = "ranged_text_attribute")]
pub struct RangedTextAttribute {
    #[serde(rename = "range")]
    pub range: Range<usize>,
    #[serde(rename = "attribute")]
    pub attribute: TextAttribute,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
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

    pub fn max_width(&self) -> Option<f64> {
        self.max_width
    }

    pub fn set_max_width(&mut self, max_width: Option<f64>) {
        self.max_width = max_width.map(|w| w.max(0.));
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
    /// The size of the text without the transform, measured by the platform that draws it.
    #[serde(skip)]
    pub measured_size: Option<na::Vector2<f64>>,
}

impl Default for TextStroke {
    fn default() -> Self {
        Self {
            text: String::default(),
            transform: Transform::default(),
            text_style: TextStyle::default(),
            measured_size: None,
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
            self.measured_size
                .unwrap_or_else(|| self.estimated_size())
                .sup(&na::vector![1.0, 1.0])
                .into(),
        ))
    }

    fn hitboxes(&self) -> Vec<Aabb> {
        vec![self.bounds()]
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
            measured_size: None,
        }
    }

    pub fn get_text_slice_for_range(&self, range: Range<usize>) -> &str {
        &self.text[range]
    }

    /// A rough guess of the size, without looking at a font.
    ///
    /// TODO: replace with the real size once the text layout library is in.
    fn estimated_size(&self) -> na::Vector2<f64> {
        let font_size = self.text_style.font_size;
        let max_width = self.text_style.max_width.unwrap_or(f64::INFINITY);
        let (width, lines) = self.text.split('\n').fold((0.0_f64, 0.0), |(w, n), line| {
            let line_width = line.chars().count() as f64 * font_size * 0.5;
            let wrapped = (line_width / max_width.max(font_size)).ceil().max(1.0);
            (w.max(line_width.min(max_width)), n + wrapped)
        });
        na::vector![width, lines * font_size * 1.4].sup(&na::vector![1.0, 1.0])
    }

    pub fn insert_text_after_cursor(&mut self, text: &str, cursor: &mut GraphemeCursor) {
        self.text.insert_str(cursor.cur_cursor(), text);

        // translate the text attributes
        self.translate_attrs_after_cursor(cursor.cur_cursor(), text.len() as i32);

        *cursor = GraphemeCursor::new(cursor.cur_cursor() + text.len(), self.text.len(), true);
    }

    pub fn remove_grapheme_before_cursor(&mut self, cursor: &mut GraphemeCursor) {
        if !self.text.is_empty() && self.text.len() >= cursor.cur_cursor() {
            let cur_pos = cursor.cur_cursor();

            if let Some(prev_pos) = cursor.prev_boundary(&self.text, 0).unwrap() {
                self.text.replace_range(prev_pos..cur_pos, "");

                // translate the text attributes
                self.translate_attrs_after_cursor(
                    prev_pos,
                    prev_pos as i32 - cur_pos as i32 + "".len() as i32,
                );
            }

            // New text length, new cursor
            *cursor = GraphemeCursor::new(cursor.cur_cursor(), self.text.len(), true);
        }
    }

    pub fn remove_grapheme_after_cursor(&mut self, cursor: &mut GraphemeCursor) {
        if !self.text.is_empty() && self.text.len() > cursor.cur_cursor() {
            let cur_pos = cursor.cur_cursor();

            if let Some(next_pos) = cursor.clone().next_boundary(&self.text, 0).unwrap() {
                self.text.replace_range(cur_pos..next_pos, "");

                // translate the text attributes
                self.translate_attrs_after_cursor(
                    cur_pos,
                    -(next_pos as i32 - cur_pos as i32) + "".len() as i32,
                );
            }

            // New text length, new cursor
            *cursor = GraphemeCursor::new(cur_pos, self.text.len(), true);
        }
    }

    pub fn remove_word_before_cursor(&mut self, cursor: &mut GraphemeCursor) {
        let cur_pos = cursor.cur_cursor();
        let prev_pos = self.get_prev_word_start_index(cur_pos);

        if cur_pos != prev_pos {
            self.text.replace_range(prev_pos..cur_pos, "");

            // translate the text attributes
            self.translate_attrs_after_cursor(
                prev_pos,
                prev_pos as i32 - cur_pos as i32 + "".len() as i32,
            );

            // New text length, new cursor
            *cursor = GraphemeCursor::new(prev_pos, self.text.len(), true);
        }
    }

    pub fn remove_word_after_cursor(&mut self, cursor: &mut GraphemeCursor) {
        let cur_pos = cursor.cur_cursor();
        let next_pos = self.get_next_word_end_index(cur_pos);

        if cur_pos != next_pos {
            self.text.replace_range(cur_pos..next_pos, "");

            // translate the text attributes
            self.translate_attrs_after_cursor(
                cur_pos,
                -(next_pos as i32 - cur_pos as i32) + "".len() as i32,
            );

            // New text length, new cursor
            *cursor = GraphemeCursor::new(cur_pos, self.text.len(), true);
        }
    }

    pub fn replace_text_between_selection_cursors(
        &mut self,
        cursor: &mut GraphemeCursor,
        selection_cursor: &mut GraphemeCursor,
        replace_text: &str,
    ) {
        let cursor_pos = cursor.cur_cursor();
        let selection_cursor_pos = selection_cursor.cur_cursor();

        let cursor_range = if cursor_pos < selection_cursor_pos {
            cursor_pos..selection_cursor_pos
        } else {
            selection_cursor_pos..cursor_pos
        };

        self.text.replace_range(cursor_range.clone(), replace_text);

        *cursor = GraphemeCursor::new(
            cursor_range.start + replace_text.len(),
            self.text.len(),
            true,
        );
        *selection_cursor = GraphemeCursor::new(
            cursor_range.start + replace_text.len(),
            self.text.len(),
            true,
        );

        self.translate_attrs_after_cursor(
            cursor.cur_cursor(),
            -(cursor_range.end as i32 - cursor_range.start as i32) + replace_text.len() as i32,
        );
    }

    /// Translate the ranged text attributes after the given cursor.
    ///
    /// Overlapping ranges are extended / shrunk
    fn translate_attrs_after_cursor(&mut self, from_pos: usize, offset: i32) {
        for attr in self.text_style.ranged_text_attributes.iter_mut() {
            if attr.range.start > from_pos {
                if offset >= 0 {
                    attr.range.start = attr
                        .range
                        .start
                        .saturating_add(offset.unsigned_abs() as usize);
                    attr.range.end = attr
                        .range
                        .end
                        .saturating_add(offset.unsigned_abs() as usize);
                } else {
                    attr.range.start = attr
                        .range
                        .start
                        .saturating_sub(offset.unsigned_abs() as usize);
                    attr.range.end = attr
                        .range
                        .end
                        .saturating_sub(offset.unsigned_abs() as usize);
                }
            } else if attr.range.end > from_pos {
                if offset >= 0 {
                    attr.range.end = attr
                        .range
                        .end
                        .saturating_add(offset.unsigned_abs() as usize);
                } else {
                    attr.range.end = attr
                        .range
                        .end
                        .saturating_sub(offset.unsigned_abs() as usize);
                }
            }
        }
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
