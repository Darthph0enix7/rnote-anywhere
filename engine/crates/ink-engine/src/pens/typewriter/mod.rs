// Modules
mod penevents;

// Imports
use super::PenStyle;
use super::pensconfig::TypewriterConfig;
use super::{ClipboardContent, PenBehaviour};
use crate::StrokeStore;
use crate::engine::{EngineView, EngineViewMut};
use crate::store::StrokeKey;
use crate::strokes::textstroke::{TextAttribute, TextStyle};
use crate::strokes::{Stroke, TextStroke};
use crate::{Camera, DrawableOnDoc, WidgetFlags};
use ink_compose::EventResult;
use ink_compose::color;
use ink_compose::ext::{AabbExt, Vector2Ext};
use ink_compose::penevent::{PenEvent, PenProgress, PenState};
use ink_compose::scene::Scene;
use ink_compose::shapes::Shapeable;
use ink_compose::style::indicators;
use ink_compose::time::Instant;
use p2d::bounding_volume::{Aabb, BoundingVolume};
use piet::RenderContext;
use std::ops::Range;
use unicode_segmentation::GraphemeCursor;

#[derive(Debug, Clone)]
pub(super) enum SelectionMode {
    /// Select individual characters.
    Caret,
    /// Select whole words.
    ///
    /// The values represent the start and end of the initially selected word.
    Word(usize, usize),
    /// Select whole lines.
    ///
    /// The values represent the start and end of the initially selected line.
    Line(usize, usize),
}

#[derive(Debug, Clone)]
pub(super) enum ModifyState {
    Idle,
    Selecting {
        selection_cursor: GraphemeCursor,
        mode: SelectionMode,
        /// Whether selecting is finished.
        ///
        /// If true, the state will get reset on the next click.
        finished: bool,
    },
    Translating {
        current_pos: na::Vector2<f64>,
    },
    AdjustTextWidth {
        start_text_width: f64,
        start_pos: na::Vector2<f64>,
        current_pos: na::Vector2<f64>,
    },
}

#[allow(clippy::large_enum_variant)]
#[derive(Debug, Clone)]
pub(super) enum TypewriterState {
    Idle,
    Start(na::Vector2<f64>),
    Modifying {
        modify_state: ModifyState,
        stroke_key: StrokeKey,
        cursor: GraphemeCursor,
        pen_down: bool,
    },
}

#[derive(Debug, Clone)]
pub struct Typewriter {
    state: TypewriterState,
    pos: Option<na::Vector2<f64>>,
    cursor_visible: bool,
    /// Whether the latest history entry belongs to the typing going on.
    /// If not, typing must not be merged into it, because it is a different change.
    typing_recorded: bool,
    /// The edited text and its position, kept while undoing because undo can remove it.
    undo_anchor: Option<(StrokeKey, na::Vector2<f64>)>,
    /// The text that undo removed while it was edited. Redo continues editing it.
    undone_text: Option<StrokeKey>,
}

impl Default for Typewriter {
    fn default() -> Self {
        Self {
            state: TypewriterState::Idle,
            pos: None,
            cursor_visible: true,
            typing_recorded: false,
            undo_anchor: None,
            undone_text: None,
        }
    }
}

impl DrawableOnDoc for Typewriter {
    fn bounds_on_doc(&self, engine_view: &EngineView) -> Option<Aabb> {
        let total_zoom = engine_view.camera.total_zoom();

        match &self.state {
            TypewriterState::Idle => None,
            TypewriterState::Start(pos) => Some(Aabb::new(
                (*pos).into(),
                (pos + na::vector![
                    Self::STATE_START_TEXT_WIDTH,
                    engine_view
                        .config
                        .pens_config
                        .typewriter_config
                        .text_style
                        .font_size
                ])
                .into(),
            )),
            TypewriterState::Modifying { stroke_key, .. } => {
                if let Some(Stroke::TextStroke(textstroke)) =
                    engine_view.store.get_stroke_ref(*stroke_key)
                {
                    let text_rect = Self::text_rect_bounds(
                        engine_view
                            .config
                            .pens_config
                            .typewriter_config
                            .text_width(),
                        textstroke,
                    );
                    let typewriter_bounds = text_rect.extend_by(
                        Self::TRANSLATE_NODE_SIZE.maxs(&Self::ADJUST_TEXT_WIDTH_NODE_SIZE)
                            / total_zoom,
                    );

                    Some(typewriter_bounds)
                } else {
                    None
                }
            }
        }
    }

    fn draw_on_doc(&self, cx: &mut Scene, engine_view: &EngineView) -> anyhow::Result<()> {
        cx.save().map_err(|e| anyhow::anyhow!("{e:?}"))?;
        let total_zoom = engine_view.camera.total_zoom();

        let draw_text_outline = |cx: &mut Scene, bounds: Aabb| {
            let stroke_width = Self::TEXT_OUTLINE_STROKE_WIDTH / total_zoom;

            cx.stroke(
                bounds.tightened(stroke_width * 0.5).to_kurbo_rect(),
                &Self::TEXT_OUTLINE_COLOR,
                stroke_width,
            );
        };

        match &self.state {
            TypewriterState::Idle => {}
            TypewriterState::Start(pos) => {
                if let Some(bounds) = self.bounds_on_doc(engine_view) {
                    // Draw the initial outline
                    draw_text_outline(cx, bounds);

                    // Draw the cursor
                    if self.cursor_visible {
                        let style = &engine_view.config.pens_config.typewriter_config.text_style;
                        TextStroke::new(String::new(), *pos, style.clone())
                            .draw_cursor(cx, 0, total_zoom);
                    }
                }
            }
            TypewriterState::Modifying {
                modify_state,
                stroke_key,
                cursor,
                ..
            } => {
                if let Some(Stroke::TextStroke(textstroke)) =
                    engine_view.store.get_stroke_ref(*stroke_key)
                {
                    let text_width = engine_view
                        .config
                        .pens_config
                        .typewriter_config
                        .text_width();
                    let text_bounds = Self::text_rect_bounds(text_width, textstroke);

                    // Draw text outline
                    draw_text_outline(cx, text_bounds);

                    // Draw the text selection
                    if let ModifyState::Selecting {
                        selection_cursor, ..
                    } = modify_state
                    {
                        let range = crate::utils::positive_range(
                            cursor.cur_cursor(),
                            selection_cursor.cur_cursor(),
                        );
                        textstroke.draw_text_selection(cx, range, total_zoom);
                    }

                    // Draw the cursor
                    if self.cursor_visible {
                        textstroke.draw_cursor(cx, cursor.cur_cursor(), total_zoom);
                    }

                    // Draw the text width adjust node
                    let adjust_text_width_node_bounds = Self::adjust_text_width_node_bounds(
                        text_bounds.mins.coords,
                        text_width,
                        engine_view.camera,
                    );
                    let adjust_text_width_node_state = match modify_state {
                        ModifyState::AdjustTextWidth { .. } => PenState::Down,
                        ModifyState::Idle | ModifyState::Selecting { .. } => {
                            if let Some(pos) = self.pos {
                                if adjust_text_width_node_bounds.contains_local_point(&pos.into()) {
                                    PenState::Proximity
                                } else {
                                    PenState::Up
                                }
                            } else {
                                PenState::Up
                            }
                        }
                        _ => PenState::Up,
                    };

                    indicators::draw_triangular_node(
                        cx,
                        adjust_text_width_node_state,
                        Self::adjust_text_width_node_center(
                            text_bounds.mins.coords,
                            text_width,
                            engine_view.camera,
                        ),
                        Self::ADJUST_TEXT_WIDTH_NODE_SIZE / total_zoom,
                        total_zoom,
                    );

                    // Draw the translate Node
                    if let Some(typewriter_bounds) = self.bounds_on_doc(engine_view) {
                        let translate_node_bounds =
                            Self::translate_node_bounds(typewriter_bounds, engine_view.camera);
                        let translate_node_state = match modify_state {
                            ModifyState::Translating { .. } => PenState::Down,
                            ModifyState::Idle | ModifyState::Selecting { .. } => {
                                if let Some(pos) = self.pos {
                                    if translate_node_bounds.contains_local_point(&pos.into()) {
                                        PenState::Proximity
                                    } else {
                                        PenState::Up
                                    }
                                } else {
                                    PenState::Up
                                }
                            }
                            _ => PenState::Up,
                        };

                        indicators::draw_rectangular_node(
                            cx,
                            translate_node_state,
                            translate_node_bounds,
                            total_zoom,
                        );
                    }
                }
            }
        }

        cx.restore().map_err(|e| anyhow::anyhow!("{e:?}"))?;
        Ok(())
    }
}

impl PenBehaviour for Typewriter {
    fn style(&self) -> PenStyle {
        PenStyle::Typewriter
    }

    fn update_state(&mut self, engine_view: &mut EngineViewMut) -> WidgetFlags {
        let mut widget_flags = WidgetFlags::default();

        // Undo can remove the text that is being edited
        if let TypewriterState::Modifying { stroke_key, .. } = &self.state {
            let store = &engine_view.store;
            let exists = matches!(
                store.get_stroke_ref(*stroke_key),
                Some(Stroke::TextStroke(_))
            );
            if !exists || store.trashed(*stroke_key).unwrap_or(false) {
                let removed = *stroke_key;
                self.state = TypewriterState::Idle;
                // Undoing the first word leaves the cursor there, so that typing can go on
                if let Some((key, pos)) = self.undo_anchor
                    && key == removed
                    && !exists
                {
                    self.state = TypewriterState::Start(pos);
                    self.undone_text = Some(key);
                }
            }
        } else if let TypewriterState::Start(_) = &self.state
            && let Some(key) = self.undone_text
            && let Some(Stroke::TextStroke(textstroke)) = engine_view.store.get_stroke_ref(key)
        {
            let len = textstroke.text.len();
            self.state = TypewriterState::Modifying {
                modify_state: ModifyState::Idle,
                stroke_key: key,
                cursor: GraphemeCursor::new(len, len, true),
                pen_down: false,
            };
            self.undone_text = None;
        }
        self.undo_anchor = None;
        self.typing_recorded = false;

        match &mut self.state {
            TypewriterState::Idle | TypewriterState::Start(_) => {}
            TypewriterState::Modifying {
                modify_state,
                stroke_key,
                cursor,
                ..
            } => match modify_state {
                ModifyState::Selecting {
                    selection_cursor, ..
                } => {
                    if let Some(Stroke::TextStroke(textstroke)) =
                        engine_view.store.get_stroke_ref(*stroke_key)
                    {
                        engine_view.config.pens_config.typewriter_config.text_style =
                            textstroke.text_style.clone();
                        engine_view
                            .config
                            .pens_config
                            .typewriter_config
                            .text_style
                            .ranged_text_attributes
                            .clear();
                        engine_view
                            .config
                            .pens_config
                            .typewriter_config
                            .set_text_width(
                                textstroke
                                    .text_style
                                    .max_width()
                                    .unwrap_or(TypewriterConfig::TEXT_WIDTH_DEFAULT),
                            );
                        update_cursors_for_textstroke(textstroke, cursor, Some(selection_cursor));

                        widget_flags.refresh_ui = true;
                    }
                }
                ModifyState::Idle
                | ModifyState::Translating { .. }
                | ModifyState::AdjustTextWidth { .. } => {
                    if let Some(Stroke::TextStroke(textstroke)) =
                        engine_view.store.get_stroke_ref(*stroke_key)
                    {
                        engine_view.config.pens_config.typewriter_config.text_style =
                            textstroke.text_style.clone();
                        engine_view
                            .config
                            .pens_config
                            .typewriter_config
                            .text_style
                            .ranged_text_attributes
                            .clear();
                        engine_view
                            .config
                            .pens_config
                            .typewriter_config
                            .set_text_width(
                                textstroke
                                    .text_style
                                    .max_width()
                                    .unwrap_or(TypewriterConfig::TEXT_WIDTH_DEFAULT),
                            );
                        update_cursors_for_textstroke(textstroke, cursor, None);

                        widget_flags.refresh_ui = true;
                    }
                }
            },
        }

        widget_flags.redraw = true;

        widget_flags
    }

    fn handle_event(
        &mut self,
        event: PenEvent,
        now: Instant,
        engine_view: &mut EngineViewMut,
    ) -> (EventResult<PenProgress>, WidgetFlags) {
        let (event_result, widget_flags) = match event {
            PenEvent::Down {
                element,
                modifier_keys,
            } => self.handle_pen_event_down(element, modifier_keys, now, engine_view),
            PenEvent::Up {
                element,
                modifier_keys,
            } => self.handle_pen_event_up(element, modifier_keys, now, engine_view),
            PenEvent::Proximity {
                element,
                modifier_keys,
            } => self.handle_pen_event_proximity(element, modifier_keys, now, engine_view),
            PenEvent::KeyPressed {
                keyboard_key,
                modifier_keys,
            } => self.handle_pen_event_keypressed(keyboard_key, modifier_keys, now, engine_view),
            PenEvent::Text { text } => self.handle_pen_event_text(text, now, engine_view),
            PenEvent::Cancel => self.handle_pen_event_cancel(now, engine_view),
        };

        (event_result, widget_flags)
    }

    fn clipboard_content(&self, engine_view: &EngineView) -> Option<ClipboardContent> {
        let (range, stroke_key) = self.selection_range()?;
        match engine_view.store.get_stroke_ref(stroke_key)? {
            Stroke::TextStroke(textstroke) if !range.is_empty() => Some(ClipboardContent::Text(
                textstroke.get_text_slice_for_range(range).to_string(),
            )),
            _ => None,
        }
    }

    fn cut_clipboard_content(
        &mut self,
        now: Instant,
        engine_view: &mut EngineViewMut,
    ) -> (Option<ClipboardContent>, WidgetFlags) {
        let content = self.clipboard_content(&engine_view.as_im());
        let widget_flags = if content.is_some() {
            self.insert_text(String::new(), None, now, engine_view)
        } else {
            WidgetFlags::default()
        };
        (content, widget_flags)
    }
}

// Update the cursors to valid positions and new text length.
fn update_cursors_for_textstroke(
    textstroke: &TextStroke,
    cursor: &mut GraphemeCursor,
    selection_cursor: Option<&mut GraphemeCursor>,
) {
    *cursor = GraphemeCursor::new(
        cursor.cur_cursor().min(textstroke.text.len()),
        textstroke.text.len(),
        true,
    );
    if let Some(selection_cursor) = selection_cursor {
        *selection_cursor = GraphemeCursor::new(
            selection_cursor.cur_cursor().min(textstroke.text.len()),
            textstroke.text.len(),
            true,
        );
    }
}

impl Typewriter {
    // The size of the translate node, located in the upper left corner.
    const TRANSLATE_NODE_SIZE: na::Vector2<f64> = na::vector![18.0, 18.0];
    /// The threshold where above it a transformation is applied. In surface coordinates.
    const TRANSLATE_OFFSET_THRESHOLD: f64 = 1.414;
    /// The threshold in x-axis direction where above it adjustments to the text width are applied. In surface coordinates.
    const ADJ_TEXT_WIDTH_THRESHOLD: f64 = 1.0;
    /// The size of the translate node, located in the upper right corner.
    const ADJUST_TEXT_WIDTH_NODE_SIZE: na::Vector2<f64> = na::vector![18.0, 18.0];
    /// The text width when the typewriter is in `Start` state.
    const STATE_START_TEXT_WIDTH: f64 = 10.0;
    /// The outline stroke width when drawing a text box outline
    const TEXT_OUTLINE_STROKE_WIDTH: f64 = 2.0;
    /// The outline color when drawing a text box outline
    const TEXT_OUTLINE_COLOR: piet::Color = color::GNOME_BRIGHTS[4].with_a8(240);

    pub(crate) fn toggle_cursor_visibility(&mut self) {
        self.cursor_visible = !self.cursor_visible;
    }

    /// Call before undo. Remembers where the edited text is, see `update_state`.
    pub(crate) fn prepare_undo(&mut self, store: &StrokeStore) {
        self.undo_anchor = match &self.state {
            TypewriterState::Modifying { stroke_key, .. } => {
                match store.get_stroke_ref(*stroke_key) {
                    Some(Stroke::TextStroke(t)) => {
                        Some((*stroke_key, t.transform.translation_part()))
                    }
                    _ => None,
                }
            }
            _ => None,
        };
    }

    /// Whether typed text ends up in the document.
    pub(crate) fn accepts_text(&self) -> bool {
        !matches!(self.state, TypewriterState::Idle)
    }

    /// Where the cursor is, from top to bottom.
    pub(crate) fn cursor_line(&self, engine_view: &EngineView) -> Option<kurbo::Line> {
        match &self.state {
            TypewriterState::Idle => None,
            TypewriterState::Start(pos) => {
                let style = &engine_view.config.pens_config.typewriter_config.text_style;
                TextStroke::new(String::new(), *pos, style.clone()).cursor_line(0)
            }
            TypewriterState::Modifying {
                stroke_key, cursor, ..
            } => match engine_view.store.get_stroke_ref(*stroke_key)? {
                Stroke::TextStroke(textstroke) => textstroke.cursor_line(cursor.cur_cursor()),
                _ => None,
            },
        }
    }

    /// The range of the current selection, if available.
    pub(crate) fn selection_range(&self) -> Option<(Range<usize>, StrokeKey)> {
        if let TypewriterState::Modifying {
            modify_state:
                ModifyState::Selecting {
                    selection_cursor, ..
                },
            stroke_key,
            cursor,
            ..
        } = &self.state
        {
            let selection_range =
                crate::utils::positive_range(cursor.cur_cursor(), selection_cursor.cur_cursor());

            Some((selection_range, *stroke_key))
        } else {
            None
        }
    }

    /// The bounds of the text rect enclosing the textstroke.
    fn text_rect_bounds(text_width: f64, textstroke: &TextStroke) -> Aabb {
        let origin = textstroke.transform.translation_part();
        Aabb::new(origin.into(), na::point![origin[0] + text_width, origin[1]])
            .merged(&textstroke.bounds())
    }

    /// The bounds of the translate node.
    fn translate_node_bounds(typewriter_bounds: Aabb, camera: &Camera) -> Aabb {
        let total_zoom = camera.total_zoom();
        Aabb::from_half_extents(
            (typewriter_bounds.mins.coords + Self::TRANSLATE_NODE_SIZE * 0.5 / total_zoom).into(),
            Self::TRANSLATE_NODE_SIZE * 0.5 / total_zoom,
        )
    }

    /// The center of the adjust text width node.
    fn adjust_text_width_node_center(
        text_rect_origin: na::Vector2<f64>,
        text_width: f64,
        camera: &Camera,
    ) -> na::Vector2<f64> {
        let total_zoom = camera.total_zoom();
        na::vector![
            text_rect_origin[0] + text_width,
            text_rect_origin[1] - Self::ADJUST_TEXT_WIDTH_NODE_SIZE[1] * 0.5 / total_zoom
        ]
    }

    /// The bounds of the adjust text width node.
    fn adjust_text_width_node_bounds(
        text_rect_origin: na::Vector2<f64>,
        text_width: f64,
        camera: &Camera,
    ) -> Aabb {
        let total_zoom = camera.total_zoom();
        let center = Self::adjust_text_width_node_center(text_rect_origin, text_width, camera);
        Aabb::from_half_extents(
            center.into(),
            Self::ADJUST_TEXT_WIDTH_NODE_SIZE * 0.5 / total_zoom,
        )
    }

    /// Insert text either at the current cursor position or, if the state is idle, in a new textstroke.
    ///
    /// Inserts at the given position, if supplied. Else at a default offset.
    pub(crate) fn insert_text(
        &mut self,
        text: String,
        preferred_pos: Option<na::Vector2<f64>>,
        now: Instant,
        engine_view: &mut EngineViewMut,
    ) -> WidgetFlags {
        let pos = preferred_pos.unwrap_or_else(|| {
            engine_view.camera.viewport().mins.coords + Stroke::IMPORT_OFFSET_DEFAULT
        });
        let mut widget_flags = WidgetFlags::default();
        let text_width = engine_view
            .config
            .pens_config
            .typewriter_config
            .text_width();
        let mut text_style = engine_view
            .config
            .pens_config
            .typewriter_config
            .text_style
            .clone();

        match &mut self.state {
            TypewriterState::Idle => {
                let text_len = text.len();
                text_style.ranged_text_attributes.clear();
                text_style.set_max_width(Some(text_width));
                let textstroke = TextStroke::new(text, pos, text_style);
                let cursor = GraphemeCursor::new(text_len, textstroke.text.len(), true);

                let stroke_key = engine_view
                    .store
                    .insert_stroke(Stroke::TextStroke(textstroke), None);

                self.state = TypewriterState::Modifying {
                    modify_state: ModifyState::Idle,
                    stroke_key,
                    cursor,
                    pen_down: false,
                };

                widget_flags |= engine_view.store.record(now);
                widget_flags.store_modified = true;
                widget_flags.resize = true;
            }
            TypewriterState::Start(pos) => {
                let text_len = text.len();
                text_style.ranged_text_attributes.clear();
                text_style.set_max_width(Some(text_width));
                let textstroke = TextStroke::new(text, *pos, text_style);
                let cursor = GraphemeCursor::new(text_len, textstroke.text.len(), true);

                let stroke_key = engine_view
                    .store
                    .insert_stroke(Stroke::TextStroke(textstroke), None);

                self.state = TypewriterState::Modifying {
                    modify_state: ModifyState::Idle,
                    stroke_key,
                    cursor,
                    pen_down: false,
                };

                widget_flags |= engine_view.store.record(now);
                widget_flags.store_modified = true;
                widget_flags.resize = true;
            }
            TypewriterState::Modifying {
                modify_state,
                stroke_key,
                cursor,
                ..
            } => match modify_state {
                ModifyState::Selecting {
                    selection_cursor, ..
                } => {
                    if let Some(Stroke::TextStroke(textstroke)) =
                        engine_view.store.get_stroke_mut(*stroke_key)
                    {
                        textstroke.replace_text_between_selection_cursors(
                            cursor,
                            selection_cursor,
                            text.as_str(),
                        );
                        engine_view.store.update_geometry_for_stroke(*stroke_key);
                        widget_flags |= engine_view
                            .document
                            .resize_autoexpand(engine_view.store, engine_view.camera);

                        self.state = TypewriterState::Modifying {
                            modify_state: ModifyState::Idle,
                            stroke_key: *stroke_key,
                            cursor: cursor.clone(),
                            pen_down: false,
                        };

                        widget_flags |= engine_view.store.record(now);
                        widget_flags.store_modified = true;
                    }
                }
                _ => {
                    if let Some(Stroke::TextStroke(textstroke)) =
                        engine_view.store.get_stroke_mut(*stroke_key)
                    {
                        textstroke.insert_text_after_cursor(text.as_str(), cursor);
                        engine_view.store.update_geometry_for_stroke(*stroke_key);
                        widget_flags |= engine_view
                            .document
                            .resize_autoexpand(engine_view.store, engine_view.camera);

                        widget_flags |= engine_view.store.record(now);
                        widget_flags.store_modified = true;
                    }
                }
            },
        }

        self.reset_blink();
        widget_flags.redraw = true;

        widget_flags
    }

    // Change the text style of the text stroke that is currently being modified.
    pub(crate) fn change_text_style_in_modifying_stroke<F>(
        &mut self,
        modify_func: F,
        now: Instant,
        engine_view: &mut EngineViewMut,
    ) -> WidgetFlags
    where
        F: FnOnce(&mut TextStyle),
    {
        let mut widget_flags = WidgetFlags::default();

        if let TypewriterState::Modifying { stroke_key, .. } = &mut self.state
            && let Some(Stroke::TextStroke(textstroke)) =
                engine_view.store.get_stroke_mut(*stroke_key)
        {
            modify_func(&mut textstroke.text_style);
            engine_view.store.update_geometry_for_stroke(*stroke_key);

            widget_flags |= engine_view.store.record(now);
            widget_flags.redraw = true;
            widget_flags.store_modified = true;
        }

        widget_flags
    }

    pub(crate) fn toggle_text_attribute_current_selection(
        &mut self,
        text_attribute: TextAttribute,
        now: Instant,
        engine_view: &mut EngineViewMut,
    ) -> WidgetFlags {
        let mut widget_flags = WidgetFlags::default();

        if let Some((selection_range, stroke_key)) = self.selection_range()
            && let Some(Stroke::TextStroke(textstroke)) =
                engine_view.store.get_stroke_mut(stroke_key)
        {
            textstroke.toggle_attrs_for_range(selection_range.clone(), text_attribute.clone());
            engine_view.store.update_geometry_for_stroke(stroke_key);

            widget_flags |= engine_view.store.record(now);
            widget_flags.redraw = true;
            widget_flags.store_modified = true;
        }

        widget_flags
    }

    pub(crate) fn remove_text_attributes_current_selection(
        &mut self,
        now: Instant,
        engine_view: &mut EngineViewMut,
    ) -> WidgetFlags {
        let mut widget_flags = WidgetFlags::default();

        if let Some((selection_range, stroke_key)) = self.selection_range()
            && let Some(Stroke::TextStroke(textstroke)) =
                engine_view.store.get_stroke_mut(stroke_key)
        {
            textstroke.remove_attrs_for_range(selection_range);
            engine_view.store.update_geometry_for_stroke(stroke_key);

            widget_flags |= engine_view.store.record(now);
            widget_flags.redraw = true;
            widget_flags.store_modified = true;
        }

        widget_flags
    }

    pub(crate) fn replace_text_attribute_current_selection(
        &mut self,
        text_attribute: TextAttribute,
        now: Instant,
        engine_view: &mut EngineViewMut,
    ) -> WidgetFlags {
        let mut widget_flags = WidgetFlags::default();

        if let Some((selection_range, stroke_key)) = self.selection_range()
            && let Some(Stroke::TextStroke(textstroke)) =
                engine_view.store.get_stroke_mut(stroke_key)
        {
            textstroke.replace_attr_for_range(selection_range, text_attribute);
            engine_view.store.update_geometry_for_stroke(stroke_key);

            widget_flags |= engine_view.store.record(now);
            widget_flags.redraw = true;
            widget_flags.store_modified = true;
        }

        widget_flags
    }

    /// Show the cursor again. The platform restarts its blinking when it passes on an event.
    fn reset_blink(&mut self) {
        self.cursor_visible = true;
    }
}
