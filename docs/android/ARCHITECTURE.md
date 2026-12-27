# Android app: design

The same app as the web version, on the same Rust engine, with native pen input and drawing. `web/src` is the reference for behaviour, sizes and texts. Differences that Android needs are listed here.

## Parts

| Package in `com.rnote.android` | Content | Reference |
|---|---|---|
| `engine` | `Native` (JNI) and `Engine`, its Kotlin wrapper | `engine/crates/ink-web*` |
| `canvas` | Drawing area: tiles, live ink, pen, touch, text input. `Editor` is its only interface for the UI | `web/src/editor` |
| `workspace` | Workspaces, folders, notes, trash, search. No UI and no engine | `web/src/workspace` |
| `ui` | Compose: theme, icons, bars, sidebar, dialogs, settings. Gets state and callbacks as parameters | `web/src/ui` |
| `app` | Open notes, autosave, recovery, import and export; connects the others | `App.svelte`, `notes.svelte.ts` |

`workspace` and `ui` do not know `engine` and `canvas`. `ui` does not know `workspace` either: `app` passes plain values in. So each part can be built and tested alone.

## Threads

The engine and its document live on the main thread, like in the browser. Loading, saving, import and export work on copies on background threads. Files are never read or written on the main thread.

## Drawing

- The drawing area is one Android `View` inside Compose. It draws 512 px tiles as in `renderer.ts`.
- Live ink goes to a front buffer (`androidx.graphics:graphics-core`), which skips the wait for the next frame. If the device does not support that, ink is drawn in the normal frame.
- Predicted points are drawn, but never stored.

## Input

| Input | Behaviour |
|---|---|
| Any stylus | Recognised by tool type, not by brand. Pressure, and all samples between two frames. The eraser end erases |
| Side buttons | First and second button, while hovering or touching, each with its action from the settings |
| Fingers | One moves the page, two move and zoom. With touch drawing on, one finger draws |
| Palm | Touch is ignored while the pen is close or touching and for a short time after. Touches the system cancels leave nothing behind |
| Taps with two and three fingers | Undo and redo. Can be changed or turned off |
| Mouse, touchpad, keyboard | As in the web app |

A pen without pressure draws with 0.5. Functions of single brands that are not reported to apps, like the double tap of some Huawei pens, can not be supported.

## Files

- A private workspace is a folder in the storage of the app. It is lost when the app is uninstalled, and the UI says so.
- A folder workspace is a folder the user picked (Storage Access Framework), with permission that survives a restart. If it is gone, the workspace stays listed and asks again.
- Private notes are written to a temporary file, then renamed. Picked folders can not do that: the recovery copy is kept until the written file has been read back.
- `.rnote`, `.pdf`, `.xopp`, images and text can be opened from other apps and shared to them.

## Limits

- Android 10 (API 29) or later. No Google services, because Huawei tablets have none.
- 64-bit ARM devices. x86_64 only for the virtual tablet.
- Colours, sizes and times are those of the web app: `web/src/app.css` and `docs/web-v2/MOTION.md`. 1 CSS px = 1 dp. Touch targets are at least 48 dp.
- The interface works from 360 dp wide phones to tablets, in both orientations, and when the window is resized.
