//! Typing, editing and formatting text through the public engine interface.

use ink_compose::penevent::{KeyboardKey, ModifierKey};
use ink_compose::penpath::Element;
use ink_compose::shapes::Shapeable;
use ink_compose::time::Instant;
use ink_engine::pens::{ClipboardContent, PenStyle};
use ink_engine::strokes::textstroke::{TextAlignment, TextAttribute};
use ink_engine::strokes::{Stroke, TextStroke};
use ink_engine::{Engine, EngineSnapshot, PenButton};
use nalgebra::vector;
use std::sync::Once;

static FONTS: Once = Once::new();

struct Typist {
    engine: Engine,
    millis: f64,
}

impl Typist {
    fn new() -> Self {
        FONTS.call_once(|| {
            let dir = concat!(env!("CARGO_MANIFEST_DIR"), "/../ink-text/fonts/");
            let names = [
                "SourceSerif4-Regular.ttf",
                "SourceSans3-Regular.ttf",
                "SourceSans3-Bold.ttf",
            ];
            let added =
                ink_engine::fonts::add(names.map(|n| std::fs::read(format!("{dir}{n}")).unwrap()));
            assert!(added.len() >= 2, "{added:?}");
        });
        let mut engine = Engine::default();
        let _ = engine.set_view_size(vector![1280.0, 800.0], 1.0);
        let _ = engine.change_pen_style(PenStyle::Typewriter, Instant::default());
        Self {
            engine,
            millis: 0.0,
        }
    }

    fn now(&mut self) -> Instant {
        self.millis += 10.0;
        Instant::from_millis_f64(self.millis)
    }

    fn click(&mut self, x: f64, y: f64) {
        let element = Element::new(vector![x, y], 0.5);
        let now = self.now();
        assert!(self.engine.pen_down(PenButton::None, element, now).0);
        let now = self.now();
        let _ = self.engine.pen_up(element, now);
    }

    fn drag(&mut self, from: (f64, f64), to: (f64, f64)) {
        let element = |p: (f64, f64)| Element::new(vector![p.0, p.1], 0.5);
        let now = self.now();
        let _ = self.engine.pen_down(PenButton::None, element(from), now);
        for i in 1..=10 {
            let t = f64::from(i) / 10.0;
            let p = (from.0 + (to.0 - from.0) * t, from.1 + (to.1 - from.1) * t);
            let now = self.now();
            let _ = self.engine.pen_move(element(p), now);
        }
        let now = self.now();
        let _ = self.engine.pen_up(element(to), now);
    }

    fn typed(&mut self, text: &str) {
        for c in text.chars() {
            let key = if c == '\n' {
                KeyboardKey::CarriageReturn
            } else {
                KeyboardKey::Unicode(c)
            };
            assert!(self.key(key), "{c:?}");
        }
    }

    fn key(&mut self, key: KeyboardKey) -> bool {
        let now = self.now();
        self.engine.key_pressed(key, now).0
    }

    fn with(&mut self, modifiers: &[ModifierKey], key: KeyboardKey) -> bool {
        self.engine.modifier_keys = modifiers.iter().copied().collect();
        let used = self.key(key);
        self.engine.modifier_keys.clear();
        used
    }

    fn strokes(&self) -> Vec<TextStroke> {
        let snapshot = self.engine.take_snapshot();
        (snapshot.stroke_components.values())
            .filter_map(|s| match s.as_ref() {
                Stroke::TextStroke(t) => Some(t.clone()),
                _ => None,
            })
            .collect()
    }

    fn text(&self) -> String {
        let strokes = self.strokes();
        assert_eq!(strokes.len(), 1);
        strokes[0].text.clone()
    }

    fn copied(&self) -> Option<String> {
        match self.engine.clipboard_content() {
            Some(ClipboardContent::Text(text)) => Some(text),
            _ => None,
        }
    }
}

const SHIFT: ModifierKey = ModifierKey::KeyboardShift;
const CTRL: ModifierKey = ModifierKey::KeyboardCtrl;

#[test]
fn typing_editing_and_saving() {
    let mut t = Typist::new();
    assert!(!t.key(KeyboardKey::Unicode('x')), "nothing was clicked yet");
    t.click(200.0, 200.0);
    assert!(t.engine.accepts_text());
    t.typed("Hello wörld\nnext");
    t.key(KeyboardKey::Home);
    t.key(KeyboardKey::BackSpace);
    t.with(&[CTRL], KeyboardKey::NavLeft);
    t.with(&[CTRL], KeyboardKey::Delete);
    t.typed("there🙂");
    t.key(KeyboardKey::BackSpace);
    assert_eq!(t.text(), "Hello there");
    let bytes = t.engine.take_snapshot().save_as_rnote_bytes().unwrap();
    let loaded = EngineSnapshot::load_from_rnote_bytes(&bytes).unwrap();
    assert_eq!(loaded.stroke_components.len(), 1);
}

#[test]
fn lines_wrap_at_the_width_and_the_cursor_moves_between_them() {
    let mut t = Typist::new();
    t.engine
        .config
        .pens_config
        .typewriter_config
        .set_text_width(200.0);
    t.click(100.0, 100.0);
    t.typed("one two three four five six seven");
    let bounds = t.strokes()[0].bounds();
    assert!(
        bounds.extents()[0] <= 201.0 && bounds.extents()[1] > 80.0,
        "{bounds:?}"
    );
    // End of the first line, although the text continues in the next one
    t.with(&[CTRL], KeyboardKey::Home);
    t.key(KeyboardKey::End);
    t.typed("X");
    let text = t.text();
    let first_line = text.split('X').next().unwrap();
    assert!(
        !first_line.is_empty() && !first_line.ends_with(' '),
        "{text}"
    );
    // Up and down return to the same place
    t.with(&[CTRL], KeyboardKey::Home);
    t.key(KeyboardKey::NavDown);
    t.key(KeyboardKey::NavUp);
    t.typed("Y");
    assert!(t.text().starts_with('Y'));
}

#[test]
fn selecting_with_keys_pen_and_clicks() {
    let mut t = Typist::new();
    t.click(100.0, 100.0);
    t.typed("alpha beta");
    t.with(&[SHIFT, CTRL], KeyboardKey::NavLeft);
    assert_eq!(t.copied().as_deref(), Some("beta"));
    let now = t.now();
    let (_, _) = t.engine.cut_clipboard_content(now);
    assert_eq!(t.text(), "alpha ");

    let b = t.strokes()[0].bounds();
    let y = b.center()[1];
    t.drag((b.mins[0] + 1.0, y), (b.maxs[0] + 5.0, y));
    assert!(t.copied().unwrap().starts_with("alpha"));
    t.click(b.mins[0] + 10.0, y);
    assert_eq!(t.copied(), None);
    let _ = t.engine.select_text_at_cursor(false);
    assert_eq!(t.copied().as_deref(), Some("alpha"));
    t.typed("Z");
    assert_eq!(t.text(), "Z ");
    assert!(t.with(&[CTRL], KeyboardKey::Unicode('a')));
    assert_eq!(t.copied().as_deref(), Some("Z "));
    assert!(
        !t.with(&[CTRL], KeyboardKey::Unicode('c')),
        "shortcuts are not text"
    );
    assert_eq!(t.text(), "Z ");
}

#[test]
fn formats_stay_with_their_text() {
    let mut t = Typist::new();
    t.click(100.0, 100.0);
    t.typed("aa bold zz");
    for _ in 0..3 {
        t.key(KeyboardKey::NavLeft);
    }
    t.with(&[SHIFT, CTRL], KeyboardKey::NavLeft);
    assert_eq!(t.copied().as_deref(), Some("bold"));
    let now = t.now();
    let _ = t
        .engine
        .toggle_text_attribute(TextAttribute::FontWeight(700), now);
    let formatted = |t: &Typist| -> Vec<String> {
        let stroke = &t.strokes()[0];
        (stroke.text_style.ranged_text_attributes.iter())
            .map(|a| stroke.text[a.range.clone()].to_string())
            .collect()
    };
    assert_eq!(formatted(&t), ["bold"]);
    t.with(&[CTRL], KeyboardKey::Home);
    t.typed("new ");
    assert_eq!(formatted(&t), ["bold"]);
    t.with(&[CTRL], KeyboardKey::Delete);
    t.with(&[CTRL], KeyboardKey::Delete);
    assert_eq!(formatted(&t), Vec::<String>::new(), "{}", t.text());
}

#[test]
fn style_changes_without_a_selection_affect_the_whole_text() {
    let mut t = Typist::new();
    t.click(100.0, 100.0);
    t.typed("text");
    let before = t.strokes()[0].bounds().extents();
    let now = t.now();
    let _ = t
        .engine
        .set_text_attribute(TextAttribute::FontSize(64.0), now);
    let _ = t.engine.set_text_alignment(TextAlignment::Center, now);
    let after = t.strokes()[0].bounds().extents();
    assert!(
        (after[1] / before[1] - 2.0).abs() < 0.1,
        "{before:?} {after:?}"
    );
    assert_eq!(
        t.engine
            .config
            .pens_config
            .typewriter_config
            .text_style
            .font_size,
        64.0
    );
}

#[test]
fn moving_clicking_an_existing_text_and_undo() {
    let mut t = Typist::new();
    t.click(200.0, 200.0);
    t.typed("move me");
    let b = t.strokes()[0].bounds();
    // The handle lies outside of the upper left corner
    let handle = (b.mins[0] - 9.0, b.mins[1] - 9.0);
    t.drag(handle, (handle.0 + 50.0, handle.1 + 80.0));
    let moved = t.strokes()[0].bounds();
    assert!(
        (moved.mins - b.mins - vector![50.0, 80.0]).norm() < 2.0,
        "{moved:?}"
    );

    t.click(1000.0, 700.0);
    assert_eq!(t.strokes().len(), 1);
    t.click(moved.maxs[0] - 1.0, moved.center()[1]);
    t.typed("!");
    assert_eq!(t.text(), "move me!");

    while t.engine.can_undo() {
        let now = t.now();
        let _ = t.engine.undo(now);
    }
    assert!(t.strokes().is_empty());
}

#[test]
fn a_click_outside_starts_the_next_text() {
    let mut t = Typist::new();
    t.click(100.0, 100.0);
    t.typed("one");
    t.click(600.0, 500.0);
    t.typed("two");
    // Also while something is selected
    t.with(&[CTRL], KeyboardKey::Unicode('a'));
    t.click(100.0, 600.0);
    t.typed("three");
    let mut texts: Vec<_> = t.strokes().into_iter().map(|s| s.text).collect();
    texts.sort();
    assert_eq!(texts, ["one", "three", "two"]);
    // A click without typing leaves nothing behind
    t.click(900.0, 100.0);
    t.click(900.0, 600.0);
    assert_eq!(t.strokes().len(), 3);
}

#[test]
fn typing_goes_on_after_undoing_the_first_word() {
    let mut t = Typist::new();
    t.click(200.0, 200.0);
    t.typed("abc def");
    let place = t.strokes()[0].bounds().mins;
    let now = t.now();
    let _ = t.engine.undo(now);
    assert_eq!(t.text(), "abc");
    let _ = t.engine.undo(now);
    assert!(t.strokes().is_empty() && t.engine.accepts_text());
    // Redo continues in the same text instead of putting a second one over it
    let _ = t.engine.redo(now);
    t.typed("!");
    assert_eq!(t.text(), "abc!");
    while t.engine.can_undo() {
        let _ = t.engine.undo(now);
    }
    t.typed("new");
    assert_eq!(t.text(), "new");
    assert!((t.strokes()[0].bounds().mins - place).norm() < 1.0);
}

#[test]
fn typing_is_not_merged_into_the_change_before_it() {
    let mut t = Typist::new();
    t.click(200.0, 200.0);
    t.typed("text");
    let b = t.strokes()[0].bounds();
    let now = t.now();
    let _ = t.engine.change_pen_style(PenStyle::Brush, now);
    t.drag((500.0, 500.0), (700.0, 520.0));
    let count = |t: &Typist| t.engine.take_snapshot().stroke_components.len();
    assert_eq!(count(&t), 2);
    let _ = t.engine.change_pen_style(PenStyle::Typewriter, now);
    t.click(b.maxs[0] - 1.0, b.center()[1]);
    t.typed("ure");
    assert_eq!(t.text(), "texture");
    let _ = t.engine.undo(now);
    assert_eq!(t.text(), "text");
    assert_eq!(count(&t), 2, "the drawing is still there");
}

#[test]
fn text_is_drawn_and_the_cursor_blinks() {
    let mut t = Typist::new();
    t.click(200.0, 200.0);
    t.typed("Ag");
    let mut scene = ink_compose::scene::Scene::new();
    t.strokes()[0].draw(&mut scene);
    let fills = |s: &ink_compose::scene::Scene| {
        s.cmds()
            .iter()
            .filter(|c| matches!(c, ink_compose::scene::DrawCmd::Fill { .. }))
            .count()
    };
    assert!(fills(&scene) >= 1);
    let shown = t.engine.pen_overlay().cmds().len();
    t.engine.blink_text_cursor();
    assert!(t.engine.pen_overlay().cmds().len() < shown);
    t.typed("x");
    assert_eq!(t.engine.pen_overlay().cmds().len(), shown);
}

#[test]
fn typing_after_moving_a_text_is_a_change_of_its_own() {
    let mut t = Typist::new();
    t.click(200.0, 200.0);
    t.typed("text");
    let b = t.strokes()[0].bounds();
    let handle = (b.mins[0] - 9.0, b.mins[1] - 9.0);
    t.drag(handle, (handle.0 + 50.0, handle.1 + 80.0));
    let moved = t.strokes()[0].bounds().mins;
    t.typed("ure");
    let now = t.now();
    let _ = t.engine.undo(now);
    assert_eq!(t.text(), "text");
    assert!((t.strokes()[0].bounds().mins - moved).norm() < 1.0);
}
