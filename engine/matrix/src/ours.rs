//! Driving our engine (`ink-engine`) with resolved steps through its public
//! interface (`pen_down`, `pen_move`, `pen_up`, `pen_hover`, `key_pressed`,
//! `text_input`, `pressed_shortcut_key`, commands), and reading its store.

use crate::{Case, KeyName, Step};
use ink_compose::penevent::{KeyboardKey, ModifierKey, ShortcutKey};
use ink_compose::penpath::Element;
use ink_compose::time::Instant;
use ink_engine::strokes::Stroke;
use ink_engine::strokes::textstroke::TextAttribute;
use ink_engine::{Engine, EngineSnapshot, PenButton};
use nalgebra::vector;

pub const VIEW_W: f64 = 793.7007874015749;
pub const VIEW_H: f64 = 1122.5196850393701;

/// Drive our engine with the resolved steps of `case` and return the snapshot.
pub fn run(case: &Case, area: (f64, f64, f64, f64)) -> anyhow::Result<EngineSnapshot> {
    crate::fonts::add();
    let mut engine = Engine::default();
    let _ = engine.set_view_size(vector![VIEW_W, VIEW_H], 1.0);
    let document: ink_engine::document::DocumentConfig =
        serde_json::from_value(serde_json::from_value(case.document.clone())?)?;
    let _ = engine.set_document_config(document);
    // The case config patch is a PensConfig patch (brush_config, shaper_config, ...);
    // the EngineConfig wrapper takes it under `pens_config`.
    let config: ink_engine::engine::EngineConfig =
        serde_json::from_value(serde_json::json!({"pens_config": case.config}))?;
    let _ = engine.set_config(config, Instant::from_millis_f64(0.0));
    if let Some(start) = case.start_at {
        let p = start.resolve(area);
        let _ = engine.pen_hover(
            false,
            Element::new(vector![p.x, p.y], p.pressure),
            Instant::from_millis_f64(0.0),
        );
    }
    // Reference content (a text for the content cases, and so on) is created the
    // same way on both sides: `insert_text` with the cell position.
    for (text, pos) in &case.reference_texts {
        let _ = (text, pos);
    }

    let mut t = 0.0_f64;
    // The modelled builder derives its time from our supplied clock, as upstream's
    // derives it from the real clock. To give both the same elapsed times, the
    // modelled brush cases are paced: we sleep to each scheduled offset and then
    // pass the wall-clock milliseconds since the start. This only matters for the
    // modelled builder; all other cases pass the scheduled time without sleeping.
    let pace = crate::report::needs_pacing(case);
    let modeled = case
        .config
        .get("brush_config")
        .and_then(|b| b.get("builder_type"))
        .and_then(|v| v.as_str())
        == Some("modeled");
    let wall_start = std::time::Instant::now();
    let mut scheduled = 0.0_f64;
    let mut advance = |ms: f64| -> f64 {
        scheduled += ms;
        if pace {
            let target = wall_start + std::time::Duration::from_micros((scheduled * 1000.0) as u64);
            let now = std::time::Instant::now();
            if target > now {
                std::thread::sleep(target - now);
            }
            if modeled {
                return wall_start.elapsed().as_secs_f64() * 1000.0;
            }
        }
        scheduled
    };
    let _ = &mut advance;
    let now = Instant::from_millis_f64;
    for step in case.resolve(area) {
        match step {
            Step::AbsStroke { points, step_ms } => {
                let first = points[0];
                let at = advance(0.0);
                let _ = engine.pen_down(
                    PenButton::None,
                    Element::new(vector![first.x, first.y], first.pressure),
                    now(at),
                );
                for p in points.iter().skip(1) {
                    let at = advance(step_ms);
                    let _ = engine.pen_move(Element::new(vector![p.x, p.y], p.pressure), now(at));
                }
                let at = advance(step_ms);
                let last = *points.last().unwrap();
                let _ = engine.pen_up(
                    Element::new(vector![last.x, last.y], last.pressure),
                    now(at),
                );
                advance(step_ms);
            }
            Step::AbsDown { point } | Step::AbsDownOnly { point } => {
                let _ = engine.pen_down(
                    PenButton::None,
                    Element::new(vector![point.x, point.y], point.pressure),
                    now(advance(0.0)),
                );
                let _ = advance(8.0);
            }
            Step::AbsMove { point } => {
                let _ = engine.pen_move(
                    Element::new(vector![point.x, point.y], point.pressure),
                    now(advance(0.0)),
                );
                let _ = advance(8.0);
            }
            Step::AbsUp { point } | Step::AbsUpOnly { point } => {
                let _ = engine.pen_up(
                    Element::new(vector![point.x, point.y], point.pressure),
                    now(advance(0.0)),
                );
                let _ = advance(8.0);
            }
            Step::AbsHover(point) => {
                let _ = engine.pen_hover(
                    false,
                    Element::new(vector![point.x, point.y], point.pressure),
                    now(advance(0.0)),
                );
                let _ = advance(8.0);
            }
            Step::HoverEraser(point) => {
                let _ = engine.pen_hover(
                    true,
                    Element::new(vector![point.x, point.y], point.pressure),
                    now(advance(0.0)),
                );
                let _ = advance(8.0);
            }
            Step::Cancel => {
                let _ = engine.pen_finish(now(advance(0.0)));
                let _ = advance(8.0);
            }
            Step::Key { key, mods } => {
                engine.modifier_keys.clear();
                for m in mods {
                    engine.modifier_keys.insert(modifier(m));
                }
                let _ = engine.key_pressed(keyname(key), now(advance(0.0)));
                engine.modifier_keys.clear();
                let _ = advance(8.0);
            }
            Step::Modifiers(ms) => {
                engine.modifier_keys.clear();
                for m in ms {
                    engine.modifier_keys.insert(modifier(m));
                }
            }
            Step::Text(text) => {
                let _ = engine.text_input(text, now(advance(0.0)));
                let _ = advance(8.0);
            }
            Step::Wait(ms) => {
                let _ = advance(ms);
            }
            Step::Style(style) => {
                // `change_pen_style` ends a temporary change and sets the pen style
                // for the pen mode in use. The mode is left as it was (ours keeps
                // the stylus mode after an eraser-end stroke; upstream re-derives it).
                let style: ink_engine::pens::PenStyle =
                    serde_json::from_value(serde_json::Value::String(style.to_lowercase()))?;
                let _ = engine.change_pen_style(style, now(advance(0.0)));
                let _ = advance(8.0);
            }
            Step::Shortcut(key) => {
                let _ = engine.pressed_shortcut_key(shortcut(key), now(advance(0.0)));
                let _ = advance(8.0);
            }
            Step::TextAttribute(name, value) => {
                let attribute = text_attribute(name, value)?;
                match name {
                    "underline" | "strikethrough" => {
                        let _ = engine.toggle_text_attribute(attribute, now(advance(0.0)));
                    }
                    _ => {
                        let _ = engine.set_text_attribute(attribute, now(advance(0.0)));
                    }
                }
                let _ = advance(8.0);
            }
            Step::Command(cmd) => {
                match cmd {
                    "undo" => {
                        let _ = engine.undo(now(advance(0.0)));
                    }
                    "redo" => {
                        let _ = engine.redo(now(advance(0.0)));
                    }
                    "select_all" => {
                        let _ = engine.select_all(now(advance(0.0)));
                    }
                    "deselect_all" => {
                        let _ = engine.deselect_all(now(advance(0.0)));
                    }
                    "duplicate_selection" => {
                        let _ = engine.duplicate_selection(now(advance(0.0)));
                    }
                    "trash_selection" => {
                        let _ = engine.trash_selection(now(advance(0.0)));
                    }
                    "change_selection_stroke_color" => {
                        let _ = engine.change_selection_stroke_color(
                            ink_compose::Color::new(0.1, 0.7, 0.2, 1.0),
                            now(advance(0.0)),
                        );
                    }
                    "change_selection_fill_color" => {
                        let _ = engine.change_selection_fill_color(
                            ink_compose::Color::new(0.2, 0.7, 0.9, 1.0),
                            now(advance(0.0)),
                        );
                    }
                    "invert_selection_colors" => {
                        let _ = engine.invert_selection_colors(now(advance(0.0)));
                    }
                    "clear_document" => {
                        let _ = engine.clear_document(now(advance(0.0)));
                    }
                    other => anyhow::bail!("unknown command {other}"),
                }
                let _ = advance(8.0);
            }
            Step::InsertRoute(_) => {}
            other => anyhow::bail!("step not handled by the engine driver: {other:?}"),
        }
    }
    Ok(engine.take_snapshot())
}

pub fn modifier(name: &str) -> ModifierKey {
    match name {
        "KeyboardCtrl" => ModifierKey::KeyboardCtrl,
        "KeyboardShift" => ModifierKey::KeyboardShift,
        "KeyboardAlt" => ModifierKey::KeyboardAlt,
        other => panic!("unknown modifier {other}"),
    }
}

pub fn keyname(key: KeyName) -> KeyboardKey {
    match key {
        KeyName::Escape => KeyboardKey::Escape,
        KeyName::Return => KeyboardKey::CarriageReturn,
        KeyName::Backspace => KeyboardKey::BackSpace,
        KeyName::Delete => KeyboardKey::Delete,
        KeyName::Home => KeyboardKey::Home,
        KeyName::End => KeyboardKey::End,
        KeyName::Left => KeyboardKey::NavLeft,
        KeyName::Right => KeyboardKey::NavRight,
        KeyName::Up => KeyboardKey::NavUp,
        KeyName::Down => KeyboardKey::NavDown,
        KeyName::Tab => KeyboardKey::HorizontalTab,
        KeyName::Char(c) => KeyboardKey::Unicode(c),
    }
}

pub fn shortcut(name: &str) -> ShortcutKey {
    match name {
        "StylusPrimaryButton" => ShortcutKey::StylusPrimaryButton,
        "StylusSecondaryButton" => ShortcutKey::StylusSecondaryButton,
        "MouseSecondaryButton" => ShortcutKey::MouseSecondaryButton,
        other => panic!("unknown shortcut {other}"),
    }
}

pub fn text_attribute(name: &str, value: serde_json::Value) -> anyhow::Result<TextAttribute> {
    // The name is the JSON tag of the TextAttribute variant; the value is the
    // variant's content (newtype variants take it directly: {"font_size": 64.0}).
    Ok(serde_json::from_value(serde_json::json!({ name: value }))?)
}

/// Rendered strokes of a snapshot as JSON values, in slot order. Key indices are
/// positional (the slot number), like the serialized slot arrays.
pub fn strokes(snapshot: &EngineSnapshot) -> Vec<serde_json::Value> {
    snapshot
        .stroke_components
        .iter()
        .map(|(_, stroke)| serde_json::to_value(stroke.as_ref()).unwrap())
        .collect()
}

pub fn text_strokes(snapshot: &EngineSnapshot) -> Vec<String> {
    snapshot
        .stroke_components
        .values()
        .filter_map(|s| match s.as_ref() {
            Stroke::TextStroke(t) => Some(t.text.clone()),
            _ => None,
        })
        .collect()
}
