//! Driving upstream `rnote-engine` 0.14.2 with the same resolved steps, through the
//! same public entry points `rnote-ui` uses (`change_pen_style`,
//! `change_pen_mode`, `handle_pen_event`, `handle_pressed_shortcut_key`, `undo`,
//! `redo`, selection commands, ...), and reading its store through
//! `Engine::take_snapshot`.

use crate::{Case, KeyName, Step};
use nalgebra::vector;
use rnote_compose::penevent::{KeyboardKey, ModifierKey, PenEvent, ShortcutKey};
use rnote_compose::penpath::Element;
use rnote_engine::Engine;
use rnote_engine::engine::EngineConfig;
use rnote_engine::pens::pensconfig::toolsconfig::VerticalSpaceToolConfig;
use rnote_engine::pens::{PenMode, PenStyle};
use rnote_engine::strokes::textstroke::TextAttribute;
use std::collections::HashSet;
use std::time::Instant;

pub const VIEW_W: f64 = 793.7007874015749;
pub const VIEW_H: f64 = 1122.5196850393701;

fn with_mods(event: PenEvent, mods: &[&str]) -> PenEvent {
    let mut event = event;
    let set: HashSet<ModifierKey> = mods.iter().map(|m| modifier(m)).collect();
    match &mut event {
        PenEvent::Down { modifier_keys, .. }
        | PenEvent::Up { modifier_keys, .. }
        | PenEvent::Proximity { modifier_keys, .. }
        | PenEvent::KeyPressed { modifier_keys, .. } => *modifier_keys = set,
        _ => {}
    }
    event
}

fn element(p: crate::Point) -> Element {
    Element::new(vector![p.x, p.y], p.pressure)
}

/// Drive upstream's engine with the resolved steps of `case` and return the
/// snapshot as JSON (the `stroke_components` / `chrono_components` / counter part).
/// `pace`: sleep until each scheduled offset, which only the modelled brush builder
/// needs (it reads the real clock); without it events are dispatched back to back.
pub fn run(
    case: &Case,
    area: (f64, f64, f64, f64),
    pace: bool,
) -> anyhow::Result<serde_json::Value> {
    let mut engine = Engine::default();
    let _ = engine.camera_set_size(vector![VIEW_W, VIEW_H]);

    let document: rnote_engine::document::DocumentConfig =
        serde_json::from_value(case.document.clone())?;
    engine.document.config = document;

    let config: EngineConfig =
        serde_json::from_value(serde_json::json!({"pens_config": case.config}))?;
    let shared: rnote_engine::engine::EngineConfigShared = config.into();
    let _ = engine.install_config(&shared, None);
    // install_config resets the pen; both sides must start from a brush pen.
    let _ = engine.change_pen_style(PenStyle::Brush);

    // The real clock: the modelled builder measures elapsed time, so the case is
    // paced by sleeping to the scheduled offsets. Ours gets the same schedule.
    let start = Instant::now();
    let mut scheduled = 0.0_f64;
    let mut advance = |ms: f64| -> Instant {
        scheduled += ms;
        if pace {
            let target = start + std::time::Duration::from_micros((scheduled * 1000.0) as u64);
            let now = Instant::now();
            if target > now {
                std::thread::sleep(target - now);
            }
        }
        Instant::now()
    };

    if let Some(start_at) = case.start_at {
        let p = start_at.resolve(area);
        let now = advance(0.0);
        let _ = engine.handle_pen_event(
            PenEvent::Proximity {
                element: element(p),
                modifier_keys: HashSet::new(),
            },
            None,
            now,
        );
    }

    for (text, pos) in &case.reference_texts {
        let _ = (text, pos);
    }

    let mut mods: Vec<&'static str> = Vec::new();
    for step in case.resolve(area) {
        match step {
            Step::AbsStroke { points, step_ms } => {
                let now = advance(0.0);
                let _ = engine.handle_pen_event(
                    with_mods(
                        PenEvent::Down {
                            element: element(points[0]),
                            modifier_keys: HashSet::new(),
                        },
                        &mods,
                    ),
                    None,
                    now,
                );
                for p in points.iter().skip(1) {
                    let now = advance(step_ms);
                    let _ = engine.handle_pen_event(
                        with_mods(
                            PenEvent::Down {
                                element: element(*p),
                                modifier_keys: HashSet::new(),
                            },
                            &mods,
                        ),
                        None,
                        now,
                    );
                }
                let now = advance(step_ms);
                let last = *points.last().unwrap();
                let _ = engine.handle_pen_event(
                    with_mods(
                        PenEvent::Up {
                            element: element(last),
                            modifier_keys: HashSet::new(),
                        },
                        &mods,
                    ),
                    None,
                    now,
                );
                advance(step_ms);
            }
            Step::AbsDown { point } | Step::AbsDownOnly { point } => {
                let now = advance(8.0);
                let _ = engine.handle_pen_event(
                    with_mods(
                        PenEvent::Down {
                            element: element(point),
                            modifier_keys: HashSet::new(),
                        },
                        &mods,
                    ),
                    None,
                    now,
                );
            }
            Step::AbsMove { point } => {
                let now = advance(8.0);
                let _ = engine.handle_pen_event(
                    with_mods(
                        PenEvent::Down {
                            element: element(point),
                            modifier_keys: HashSet::new(),
                        },
                        &mods,
                    ),
                    None,
                    now,
                );
            }
            Step::AbsUp { point } | Step::AbsUpOnly { point } => {
                let now = advance(8.0);
                let _ = engine.handle_pen_event(
                    PenEvent::Up {
                        element: element(point),
                        modifier_keys: HashSet::new(),
                    },
                    None,
                    now,
                );
            }
            Step::AbsHover(point) => {
                let now = advance(8.0);
                let _ = engine.handle_pen_event(
                    PenEvent::Proximity {
                        element: element(point),
                        modifier_keys: HashSet::new(),
                    },
                    None,
                    now,
                );
            }
            Step::HoverEraser(point) => {
                let now = advance(8.0);
                let _ = engine.handle_pen_event(
                    PenEvent::Proximity {
                        element: element(point),
                        modifier_keys: HashSet::new(),
                    },
                    None,
                    now,
                );
            }
            Step::Cancel => {
                let now = advance(8.0);
                let _ = engine.handle_pen_event(PenEvent::Cancel, None, now);
            }
            Step::Key { key, mods } => {
                let now = advance(8.0);
                let _ = engine.handle_pen_event(
                    with_mods(
                        PenEvent::KeyPressed {
                            keyboard_key: keyname(key),
                            modifier_keys: HashSet::new(),
                        },
                        mods,
                    ),
                    None,
                    now,
                );
            }
            Step::Modifiers(ms) => {
                mods = ms.to_vec();
            }
            Step::Text(text) => {
                let now = advance(8.0);
                let _ = engine.handle_pen_event(PenEvent::Text { text }, None, now);
            }
            Step::Wait(ms) => {
                advance(ms);
            }
            Step::Style(style) => {
                advance(8.0);
                let style: PenStyle =
                    serde_json::from_value(serde_json::Value::String(style.to_lowercase()))?;
                let _ = engine.change_pen_style(style);
            }
            Step::Shortcut(key) => {
                let now = advance(8.0);
                let _ = engine.handle_pressed_shortcut_key(shortcut(key), now);
            }
            Step::TextAttribute(name, value) => {
                let now = advance(8.0);
                apply_text_attribute(&mut engine, name, value, now)?;
            }
            Step::Command(cmd) => {
                let now = advance(8.0);
                match cmd {
                    "undo" => {
                        let _ = engine.undo(now);
                    }
                    "redo" => {
                        let _ = engine.redo(now);
                    }
                    "select_all" => {
                        let _ = engine.select_all_strokes();
                    }
                    "deselect_all" => {
                        let _ = engine.deselect_all_strokes();
                    }
                    "duplicate_selection" => {
                        let _ = engine.duplicate_selection();
                    }
                    "trash_selection" => {
                        let _ = engine.trash_selection();
                    }
                    "change_selection_stroke_color" => {
                        let _ = engine.change_selection_stroke_colors(rnote_compose::Color::new(
                            0.1, 0.7, 0.2, 1.0,
                        ));
                    }
                    "change_selection_fill_color" => {
                        let _ = engine.change_selection_fill_colors(rnote_compose::Color::new(
                            0.2, 0.7, 0.9, 1.0,
                        ));
                    }
                    "invert_selection_colors" => {
                        let _ = engine.invert_selection_colors();
                    }
                    "clear_document" => {
                        // No public "clear" in upstream's engine but `clear` wipes the
                        // whole store (history too); the matrix uses the selection path
                        // for deletion instead (Ctrl+A, Delete).
                        let _ = engine.clear();
                    }
                    other => anyhow::bail!("unknown command {other}"),
                }
            }
            Step::InsertRoute(_) => {}
            other => anyhow::bail!("step not handled by the upstream driver: {other:?}"),
        }
    }
    let snapshot = engine.take_snapshot();
    Ok(serde_json::to_value(&snapshot)?)
}

fn apply_text_attribute(
    engine: &mut Engine,
    name: &str,
    value: serde_json::Value,
    _now: Instant,
) -> anyhow::Result<()> {
    match name {
        "font_size" => {
            let size = value.as_f64().unwrap_or(32.0);
            let _ = engine.text_selection_change_style(|style| style.font_size = size);
        }
        "font_weight" => {
            let weight = value.as_u64().unwrap_or(500) as u16;
            let _ = engine.text_selection_change_style(|style| style.font_weight = weight);
        }
        "text_color" => {
            let color: rnote_compose::Color = serde_json::from_value(value)?;
            let _ = engine.text_change_color(color);
        }
        "font_style" => {
            let style: rnote_engine::strokes::textstroke::FontStyle =
                serde_json::from_value(value)?;
            let _ = engine.text_selection_change_style(|s| s.font_style = style);
        }
        "underline" => {
            let _ = engine.text_selection_toggle_attribute(TextAttribute::Underline(true));
        }
        "strikethrough" => {
            let _ = engine.text_selection_toggle_attribute(TextAttribute::Strikethrough(true));
        }
        "font_family" => {
            let family = value.as_str().unwrap_or("Sunset").to_string();
            let _ = engine.text_selection_change_style(|s| s.font_family = family.clone());
        }
        other => anyhow::bail!("unknown text attribute {other}"),
    }
    Ok(())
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

#[allow(dead_code)]
fn _unused(_: VerticalSpaceToolConfig, _: PenMode) {}
