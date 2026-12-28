# Pen system and input events

This document describes the upstream desktop pen system in `crates/` (Rnote 0.14.2). The shared engine ports it to `engine/crates/ink-engine/src/pens` and `engine/crates/ink-compose/src/penevent.rs`.

The pen system translates input events into strokes and edits. It is
stateful and uses a combination of `PenHolder`, `PenBehaviour`, and
per-pen state machines.

Key files:
- `crates/rnote-engine/src/pens/penholder.rs`
- `crates/rnote-engine/src/pens/penbehaviour.rs`
- `crates/rnote-engine/src/pens/mod.rs`
- `crates/rnote-compose/src/penevent.rs`

## Pen events

`PenEvent` is a stateless event model:

- `Down { element, modifier_keys }`
- `Up { element, modifier_keys }`
- `Proximity { element, modifier_keys }`
- `KeyPressed { keyboard_key, modifier_keys }`
- `Text { text }`
- `Cancel`

Events intentionally avoid a `Motion` type; motion is encoded by
repeated `Down`/`Proximity` events.

See `crates/rnote-compose/src/penevent.rs`.

## Pen holder

`PenHolder` owns:

- `pen_mode_state`: current pen mode (pen/eraser) and overrides.
- `current_pen`: active `Pen` variant.
- `backlog_policy`: input backlog handling.
- shortcut toggle state.

It routes events to the current pen, handles style changes, and
processes shortcut keys.

Backlog policies per pen style (see `handle_changed_pen_style`):

- Brush: limit 4ms
- Shaper: limit 8ms
- Typewriter/Eraser/Selector: limit 33ms
- Tools: disable

## Pen variants

`Pen` is an enum with these variants:

- Brush
- Shaper
- Typewriter
- Eraser
- Selector
- Tools

Each implements `PenBehaviour` for init, event handling, drawing, and
clipboard interaction.

## Brush

File: `pens/brush.rs`.

Flow:

- On `Down`, create a new `BrushStroke` with a preview style and insert
  into store.
- `PenPath` is built by a builder (`Simple`, `Curved`, or `Modeled`).
- New segments append cached images for fast feedback.
- On finish, stroke style is replaced with final configured style,
  geometry is updated, and rendering is regenerated.

## Shaper

File: `pens/shaper.rs`.

Flow:

- On `Down`, start a shape builder (line, rectangle, bezier, etc.).
- Builder emits `Shape` instances; each becomes a `ShapeStroke`.
- Constraints can be toggled with Ctrl (invert enabled state).
- On finish, updates geometry and renders.

## Typewriter

File: `pens/typewriter/mod.rs`.

Flow:

- Supports inserting text, selection, and attribute edits.
- Maintains cursor and selection state with `GraphemeCursor`.
- Draws cursor and selection overlay on top of strokes.
- Uses periodic tasks to blink cursor (`BlinkTypewriterCursor`).

## Shortcuts

Shortcuts map `ShortcutKey` to `ShortcutAction::ChangePenStyle` with a
mode:

- `Temporary`: override while key is pressed.
- `Permanent`: switch style.
- `Toggle`: toggle between current and target.
- `Disabled`: ignore.

Default mappings are in `crates/rnote-engine/src/pens/shortcuts.rs`.
