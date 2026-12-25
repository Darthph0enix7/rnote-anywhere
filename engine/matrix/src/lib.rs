//! Shared cases and helpers for the tool-combination matrix.
//!
//! A case is a small script of real pen events (down, moves, up, keys, text) with
//! pen settings applied before it runs. The same script drives our engine
//! (`ink-engine`) and upstream `rnote-engine`, on a fresh engine for each side, and
//! the resulting stroke stores are compared.
//!
//! See README.md for commands, the report structure and the comparison rules.

pub mod cases;
pub mod fonts;
pub mod ours;
pub mod report;
pub mod upstream;

/// A4 at 96 dpi, in dot space (the default Rnote page format).
pub const PAGE_W: f64 = 793.7007874015749;
pub const PAGE_H: f64 = 1122.5196850393701;

/// Cells per page: 3 columns x 6 rows of 250 x 150, with a label strip above each cell.
pub const CELL_W: f64 = 250.0;
pub const CELL_H: f64 = 150.0;
/// Margin around the page content.
pub const PAGE_MARGIN: f64 = 10.0;
pub const GRID_COLS: usize = 3;
pub const GRID_ROWS: usize = 6;
pub const PER_PAGE: usize = GRID_COLS * GRID_ROWS;
/// Height of the label strip above a cell.
pub const LABEL_H: f64 = 14.0;
/// Padding between a cell edge and the drawable inner area.
pub const CELL_PAD: f64 = 10.0;

/// Page origin of the cell with the given index (absolute page coordinates).
pub fn cell_origin(index: usize) -> (f64, f64) {
    let slot = index % PER_PAGE;
    let col = (slot % GRID_COLS) as f64;
    let row = (slot / GRID_COLS) as f64;
    (PAGE_MARGIN + col * CELL_W, PAGE_MARGIN + row * CELL_H)
}

/// How many pages the matrix pages span.
pub fn page_count(case_count: usize) -> usize {
    case_count.div_ceil(PER_PAGE)
}

/// The inner drawing area of a cell: (x, y, width, height) relative to the page.
pub fn cell_area(index: usize) -> (f64, f64, f64, f64) {
    let (x, y) = cell_origin(index);
    (
        x + CELL_PAD,
        y + LABEL_H,
        CELL_W - 2.0 * CELL_PAD,
        CELL_H - LABEL_H - CELL_PAD,
    )
}

/// A pen contact: position (document coordinates) and pressure in [0, 1].
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Point {
    pub x: f64,
    pub y: f64,
    pub pressure: f64,
}

impl Point {
    pub const fn new(x: f64, y: f64, pressure: f64) -> Self {
        Self { x, y, pressure }
    }
}

/// A local point inside a cell, in fractions of the inner area, and its pressure.
/// The driver resolves it against the cell that precedes the case.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Rel {
    pub fx: f64,
    pub fy: f64,
    pub pressure: f64,
}

impl Rel {
    pub const fn new(fx: f64, fy: f64, pressure: f64) -> Self {
        Self { fx, fy, pressure }
    }

    pub fn resolve(&self, area: (f64, f64, f64, f64)) -> Point {
        Point::new(
            area.0 + self.fx * area.2,
            area.1 + self.fy * area.3,
            self.pressure,
        )
    }
}

/// One step of a case script.
#[derive(Debug, Clone)]
pub enum Step {
    /// Pen down (the first point), moves (the rest), then pen up at the last point.
    /// Points are relative to the case's cell. `step_ms` is the time between events.
    Stroke { points: Vec<Rel>, step_ms: f64 },
    /// Pen down, moves, up: the points are absolute document coordinates.
    AbsStroke { points: Vec<Point>, step_ms: f64 },
    /// Pen over the surface without touching.
    Hover(Rel),
    /// Hover at an absolute position.
    AbsHover(Point),
    /// Wait without an event.
    Wait(f64),
    /// Pen down at an absolute point (no moves), up, at the pressure given.
    AbsDown { point: Point },
    /// Pen up at an absolute point, without a preceding down recorded here
    /// (the driver knows whether the pen is down).
    AbsUp { point: Point },
    /// Pen down at the absolute point (no up).
    AbsDownOnly { point: Point },
    /// Pen move to the absolute point while down.
    AbsMove { point: Point },
    /// Pen up at the absolute point.
    AbsUpOnly { point: Point },
    /// Cancel the current contact (platform event).
    Cancel,
    /// Hover at an absolute point, with the eraser end flag.
    HoverEraser(Point),
    /// Key press, with the given modifier keys held for the duration of the event.
    Key {
        key: KeyName,
        mods: &'static [&'static str],
    },
    /// Set the held modifier keys (applies to all later events until changed).
    Modifiers(&'static [&'static str]),
    /// Set one text attribute through the engine's public attribute command
    /// (`set_text_attribute` for ours; any selection command for upstream). The
    /// name is the JSON tag of `TextAttribute` (`font_size`, `font_weight`, ...),
    /// the value its contents.
    TextAttribute(&'static str, serde_json::Value),
    /// Text input event.
    Text(String),
    /// Pressed shortcut key (stylus button). Upstream handles these through
    /// `handle_pressed_shortcut_key` and our engine through `pressed_shortcut_key`.
    Shortcut(&'static str),
    /// Change the pen style before the step (`Brush`, `Shaper`, `Eraser`, ...).
    Style(&'static str),
    /// Engine command: undo, redo, select_all, deselect_all, duplicate_selection,
    /// trash_selection, change_selection_stroke_color, change_selection_fill_color,
    /// invert_selection_colors, clear_document, import strokes.
    Command(&'static str),
    /// Put the given strokes (JSON, our format) into the document directly, as
    /// imported strokes would be. Used for pre-existing content such as texts.
    InsertRoute(&'static str),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum KeyName {
    Escape,
    Return,
    Backspace,
    Delete,
    Home,
    End,
    Left,
    Right,
    Up,
    Down,
    Tab,
    Char(char),
}

impl KeyName {
    pub fn key(k: char) -> Self {
        Self::Char(k)
    }
}

/// A case: settings + script, run on a fresh engine on both sides.
#[derive(Debug, Clone)]
pub struct Case {
    /// Stable identifier, e.g. `brush:marker/cured/linear/thin/opaque`.
    pub id: String,
    /// Short label drawn above the cell on pages.
    pub label: String,
    /// Group used for counts, e.g. `brush`.
    pub group: String,
    /// Text annotation for pages (not drawn by our engine; used for reference).
    pub expects: &'static str,
    /// Engine config patch (JSON), in our engine's `EngineConfig` schema. Applied with
    /// serde: unknown keys are rejected, so a typo fails loudly.
    pub config: serde_json::Value,
    /// Document config patch (JSON), in our `DocumentConfig` schema.
    pub document: serde_json::Value,
    /// The script.
    pub steps: Vec<Step>,
    /// Where the pen is when the case starts, as absolute coordinates (cursor
    /// position for the typewriter as well).
    pub start_at: Option<Rel>,
    /// Unused placeholder for content created before the script through
    /// `insert_text` (which differs between the engines for text strokes); the
    /// content cases draw their content with the shaper instead.
    pub reference_texts: Vec<(String, Rel)>,

    /// Whether the case is rendered on a page (drawing comparison). Behaviour-only
    /// cases still run in the engine comparison.
    pub on_page: bool,
    /// Do not compare the store after the case (the case only checks survival/previews).
    pub skip_store_compare: bool,
    /// A note about an expected difference, keyed to DIVERGENCES.md, when known.
    pub known: &'static str,
    /// Pen style in force before the case's own steps, used by
    /// `cases::with_shaper_content` to switch back after the content shaper strokes
    /// ("Brush" for brush cases, "Selector"/"Tools" for those).
    pub pen_after_content: &'static str,
}

impl Case {
    pub fn new(group: &str, id: &str) -> Self {
        Self {
            id: format!("{group}:{id}"),
            label: id.replace('/', " "),
            group: group.to_string(),
            expects: "",
            config: serde_json::json!({}),
            document: serde_json::json!({}),
            steps: Vec::new(),
            start_at: None,
            reference_texts: Vec::new(),
            on_page: true,
            skip_store_compare: false,
            known: "",
            pen_after_content: "Brush",
        }
    }

    pub fn config(mut self, patch: serde_json::Value) -> Self {
        self.config = merge_json(self.config, patch);
        self
    }

    pub fn document(mut self, patch: serde_json::Value) -> Self {
        self.document = merge_json(self.document, patch);
        self
    }

    pub fn step(mut self, step: Step) -> Self {
        self.steps.push(step);
        self
    }

    pub fn steps(mut self, steps: Vec<Step>) -> Self {
        self.steps.extend(steps);
        self
    }

    pub fn start(mut self, fx: f64, fy: f64) -> Self {
        self.start_at = Some(Rel::new(fx, fy, 0.0));
        self
    }

    pub fn reference_text(mut self, text: &str, fx: f64, fy: f64) -> Self {
        self.reference_texts
            .push((text.to_string(), Rel::new(fx, fy, 0.5)));
        self
    }

    pub fn behaviour(mut self) -> Self {
        self.on_page = false;
        self
    }

    pub fn skip_compare(mut self) -> Self {
        self.skip_store_compare = true;
        self
    }

    pub fn known(mut self, note: &'static str) -> Self {
        self.known = note;
        self
    }

    pub fn skip(mut self) -> Self {
        self.skip_store_compare = true;
        self
    }

    /// Resolve the script to absolute events.
    pub fn resolve(&self, area: (f64, f64, f64, f64)) -> Vec<Step> {
        self.steps
            .iter()
            .map(|s| match s {
                Step::Stroke { points, step_ms } => Step::AbsStroke {
                    points: points.iter().map(|r| r.resolve(area)).collect(),
                    step_ms: *step_ms,
                },
                Step::Hover(r) => Step::AbsHover(r.resolve(area)),
                other => other.clone(),
            })
            .collect()
    }
}

/// Deep merge of two JSON values, `patch` winning. Objects merge recursively.
pub fn merge_json(base: serde_json::Value, patch: serde_json::Value) -> serde_json::Value {
    match (base, patch) {
        (serde_json::Value::Object(mut a), serde_json::Value::Object(b)) => {
            for (k, v) in b {
                let old = a.remove(&k).unwrap_or(serde_json::Value::Null);
                a.insert(k, merge_json(old, v));
            }
            serde_json::Value::Object(a)
        }
        (_, patch) => patch,
    }
}
