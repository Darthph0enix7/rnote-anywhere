# Android app: design

The same app as the web version, on the same Rust engine, with native pen input and drawing. `web/src` is the reference for behaviour, sizes and texts. Differences that Android needs are listed here. Current version is 0.1.3 (versionCode 4).

## Parts

| Package in `com.rnote.android` | Content | Reference |
|---|---|---|
| `engine` | `Native` (JNI), `Engine`, its Kotlin wrapper, `Values` and background export helpers | `engine/crates/ink-android` |
| `canvas` | Drawing area: tiles, live ink, pen, touch, text input, background, fonts, sounds and `PenLog`. `Editor` is its only interface for the UI | `web/src/editor` |
| `workspace` | Workspaces, folders, notes, trash, search. No UI and no engine | `web/src/workspace` |
| `transfer` | Import, export, clipboard, shared files and last used import/export settings | `engine/crates/ink-transfer` |
| `ui` | Compose: theme, icons, bars, sidebar, dialogs, settings, notebooks and overview. Gets state and callbacks as parameters | `web/src/ui` |
| `app` | `MainActivity`, `AppModel` and `AppRoot`: open notes, autosave, recovery, settings, outside files; connects the others | `App.svelte`, `notes.svelte.ts` |

`workspace` and `ui` do not know `engine` and `canvas`. `ui` does not know `workspace` either: `app` passes plain values in. So each part can be built and tested alone.

## Threads

- The engine and its document live on the main thread, like in the browser. Loading, saving, import and export work on copies on background threads. Files are never read or written on the main thread.
- Workspace operations run on `Dispatchers.IO` and report changes to the caller; the state is read without blocking.
- Settings are written under a lock and replaced atomically. Changes made before the stored file was read are applied on top of it. A damaged file is kept as `settings.json.damaged`.
- Autosave writes after a pause in changes and no later than its longest delay. Only one write runs at a time; a failed one is tried again after a growing pause.
- The renderer collects what each tile shows on the main thread and draws tiles on other threads. A failed tile is tried again with a growing pause.

## Drawing

- The drawing area is one Android `View` (`CanvasView`) inside Compose. `Renderer` draws 512 x 512 px tiles. Every tile has two layers: the page with everything below ink, and the ink.
- Live ink of every pen is drawn in the window through the renderer, like every other pen. There is no separate low latency front buffer and no `Low-Latency Ink` setting. The old `low_latency_ink` field is kept only as an unknown field in old settings files.
- A finished stroke stays as live ink until all visible tiles contain it. The last preview of a shape is held while tiles catch up, so a finished shape does not flash away.
- A highlighter stroke is shown between the page and ink layers while it is drawn, where it will end up.
- Predicted points are drawn, but never stored.
- Page colour and pattern are part of the tiles. Page borders and the origin cross are drawn over the tiles every frame at the current scale, so they stay sharp at any zoom.

## Interface

- The window is Compose in `ui/window`: header, tabs, toolbar, colour bar, settings bar, sidebar and settings popover layer. The sidebar holds either the workspace browser (`ui/notebooks`) or the settings page (`ui/settingspage`). The tab overview is in `ui/overview`, dialogs are in `ui/dialogs`, and shared components, theme, icons and motion are in `ui/components`, `ui/theme`, `ui/icons` and `ui/motion`.
- Tool configuration popovers use the desktop card and row design in `ui/window/PopRows.kt` and `WindowSettingsPops.kt`: Brush Styles, Shape Builders, Brush Configuration, Shape Configuration, Vertical-Space Tool Configuration, Font and Emoji. The Texture combo in the Textured Style has Dots and Bristles.
- Tabs close with an X only, have no menu, and can be dragged to reorder.
- Dialogs cover save, export, PDF import, Xournal++ import, edit document, shortcuts, about, colour and confirmation questions. Closing a question with X, Back or a tap outside never chooses an answer that loses work.
- The Pen Test area in the settings page draws test strokes and shows the device, Android version, tool, action, pressure, tilt, buttons and samples per second. Copy Information puts the report on the clipboard, with the Huawei double tap system setting and the latest `PenLog` lines.
- `PenLog` keeps the latest 600 raw pen, key and action lines for finding problems with a tablet. It is written on the main thread only.
- Colours, sizes and times are those of the web app: `web/src/app.css` and `docs/web/MOTION.md`. 1 CSS px = 1 dp. Touch targets are at least 48 dp. Reduced motion turns animations off.

## Input

| Input | Behaviour |
|---|---|
| Any stylus | Recognised by tool type, not by brand. Pressure and all samples between two frames. The eraser end erases |
| Side buttons | First and second button, while hovering or touching. Their actions live only in the engine configuration under `pens.shortcuts`. The second button can move the page instead |
| Huawei pen double tap | Read from the Huawei broadcast or key 718 while the window has focus. The action is set under Pen -> Pen Double Tap and defaults to switching between pen and eraser. Repeated reports within 400 ms are ignored |
| Fingers | One moves the page, two move and zoom. With touch drawing on, one finger draws. Two and three finger taps undo and redo, and two-finger long press can switch tools, all configurable |
| Palm | Touch is ignored while the pen is close or touching and for a short time after. A finger contact wider than 110 dp is ignored, so a palm cannot trigger taps or a long press. A palm beside a finger does not count as a finger of a gesture. Touches the system cancels leave nothing behind |
| Mouse, touchpad, keyboard | As in the web app. Samsung pen button action codes 211 to 214 are also read. Volume keys can be assigned an action |

A pen without pressure draws with 0.5. Only functions the system reports to apps can be used. The Huawei double tap is read from its broadcast or key; functions that stay inside the pen or the system can not be seen.

## Files and settings

- A private workspace is a folder in the storage of the app at `filesDir/rnote-workspaces/<id>`. It is lost when the app is uninstalled, and the UI says so.
- A folder workspace is a folder the user picked (Storage Access Framework), with permission that survives a restart. If the folder or permission is gone, the workspace stays listed and asks again.
- Private notes are written to a temporary file, then renamed. Picked folders can not do that: the recovery copy is kept until the written file has been read back.
- `.rnote`, `.pdf`, `.xopp`, images and text can be opened from other apps and shared to them.
- Settings are JSON in the app folder with the field names of desktop Rnote and the web app. Unknown fields survive a round trip, and a known field with an unknown value falls back to its default alone.
- Pen side button actions and the two-finger long press action are stored only in the engine configuration (`pens.shortcuts`), never a second time in app settings.
- Import and export settings are stored as JSON with the text the engine reads.

## Limits

- Android 10 (API 29) or later. No Google services, because Huawei tablets have none.
- 64-bit ARM devices. x86_64 only for the virtual tablet.
- The interface works from 360 dp wide phones to tablets, in both orientations, and when the window is resized.
