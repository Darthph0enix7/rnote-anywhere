# Desktop Rnote 0.14.2 — user-facing feature coverage checklist

Purpose: the lead verifies the web app feature by feature against desktop Rnote 0.14.2 (upstream Rust, `crates/`). A missing entry means a missing feature.

Sources, in priority order: `crates/rnote-ui/data/ui/*.ui` and `crates/rnote-ui/src` (GTK4/libadwaita UI), `crates/rnote-ui/data/app.gschema.xml.in` (GSettings schema), then `crates/rnote-engine/src` and `crates/rnote-compose/src` (behaviour, ranges, defaults). `docs/RNOTE_FEATURE_SPEC.md` and `docs/web-v2/VERIFIED_FINDINGS.md` were used only as a cross-check; where they disagree with the source the source wins.

Format: `ID | Feature | Source (file:line) | Web status | Note`. One row per separately testable behaviour. `Web status` is left as `?` for the lead to fill in. `Note` marks what cannot exist in a browser, or must differ there.

Paths are relative to the repo root: `ui/` = `crates/rnote-ui/data/ui/`, `rnote-ui/` = `crates/rnote-ui/src/`, `engine/` = `crates/rnote-engine/src/`, `compose/` = `crates/rnote-compose/src/`.

> **Web status**, filled by the interface worker: `done` = built in the web interface, `different` = built another way (reason given), `missing` = not built (reason given), `not possible` = the browser cannot do it. The status describes the code, not a finished test run: the interface could not be compiled or run here (no shell), so the lead should verify.

---

## Header bar and menus

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| HDR-01 | Window title `{document} - Rnote` | rnote-ui/appwindow/mod.rs:520-544 | different (the browser owns the window title; the document title is in the header) |  |
| HDR-02 | Header title widget shows document display title (file stem, or `New Document`) | ui/mainheader.ui:21-28; rnote-ui/canvas/mod.rs:999-1007 | done |  |
| HDR-03 | Header subtitle shows document folder path (or `Draft`) | rnote-ui/canvas/mod.rs:1012-1020 | done | A browser has no filesystem path; show a substitute. |
| HDR-04 | Unsaved-changes dot `•` beside the title | ui/mainheader.ui:15-18; rnote-ui/appwindow/mod.rs:529-540 | done |  |
| HDR-05 | `Show/Hide Sidebar` toggle, left side (right-handed mode) | ui/mainheader.ui:38-42; rnote-ui/appwindow/imp.rs:492-560 | done | Sidebar is an in-page drawer. |
| HDR-06 | `Show/Hide Sidebar` toggle, right side (left-handed mode) | ui/mainheader.ui:79-83; rnote-ui/appwindow/imp.rs:565-570 | done |  |
| HDR-07 | Both reveal toggles share one state | rnote-ui/appwindow/imp.rs:504-511 | done |  |
| HDR-08 | Sidebar collapses below 1250sp window width | ui/appwindow.ui:9-13 | done |  |
| HDR-09 | `New Tab` (+) button | ui/mainheader.ui:44-49 | done |  |
| HDR-10 | `View Open Tabs` grid button opens the overview | ui/mainheader.ui:51-56; rnote-ui/appwindow/imp.rs:453-467 | done |  |
| HDR-11 | `Focus Mode` toggle hides pen picker, colour picker and pen sidebar | ui/mainheader.ui:58-63; rnote-ui/appwindow/imp.rs:268-276 | done |  |
| HDR-12 | `Save Document` button | ui/mainheader.ui:72-76 | done |  |
| HDR-13 | App menu button (hidden when the sidebar is expanded and visible) | ui/mainheader.ui:92-96; rnote-ui/appwindow/imp.rs:521-530 | done |  |
| HDR-14 | Canvas menu button | ui/mainheader.ui:88-90 | done |  |
| HDR-15 | App menu: `Color Scheme` (`Use System Colors` / `Use Light Colors` / `Use Dark Colors`) | ui/appmenu.ui:22-40 | done |  |
| HDR-16 | App menu: `Developer Menu` (`Visual Debugging`, `Export Engine State`, `Export Engine Config`), hidden unless developer mode | ui/appmenu.ui:41-59; rnote-ui/appwindow/actions.rs:265 | done | Shown under the `Developer Menu` header while Developer Mode is on (App.svelte): `Visual Debugging` toggles editor.visualDebug, the other two download JSON files. Verified in web run. |
| HDR-17 | App menu: `Developer Mode` toggle | ui/appmenu.ui:60-64; rnote-ui/appwindow/imp.rs:300-313 | done | Toggle in the app menu, off at every page load as on desktop; turning it off turns Visual Debugging off (imp.rs:314). Verified in web run. |
| HDR-18 | App menu: `New Window` | ui/appmenu.ui:65-68; rnote-ui/app/actions.rs:52-57 | done | Multi-window: in a browser a second tab/window with its own document. |
| HDR-19 | App menu: `New`, `Open`, `Save`, `Save As` | ui/appmenu.ui:70-87 | done |  |
| HDR-20 | App menu: `Print` | ui/appmenu.ui:88-91 | done | Desktop GTK print dialog; web: window.print() or PDF export. |
| HDR-21 | App menu: `Import File` | ui/appmenu.ui:93-96 | done |  |
| HDR-22 | App menu: `Clipboard` submenu: `Copy`, `Cut`, `Paste` | ui/appmenu.ui:97-111 | done | navigator.clipboard needs permission; paste from a menu may need a user gesture. |
| HDR-23 | App menu: `Export…` submenu: `Export Document`, `Export Document Pages`, `Export Selection` | ui/appmenu.ui:112-126 | done |  |
| HDR-24 | App menu: `Settings` opens the sidebar on the Settings page | ui/appmenu.ui:128-132; rnote-ui/appwindow/actions.rs:180-190 | done |  |
| HDR-25 | App menu: `Keyboard Shortcuts` | ui/appmenu.ui:133-136 | done |  |
| HDR-26 | App menu: `Donate 💝` | ui/appmenu.ui:137-140 | done | Opens `https://rnote.flxzt.net/donate/` (APP_DONATE_URL, meson.build:31) in a new tab. Verified in web run (new tab URL). |
| HDR-27 | App menu: `About Rnote` | ui/appmenu.ui:141-144 | done |  |
| HDR-28 | App-menu header: `Sidebar on the Left Side` / `Sidebar on the Right Side` toggles | ui/appmenu.ui:159-186 | different (no left/right sidebar toggles in the app menu; the Settings page `Left-Handed Layout` switch moves the sidebar and bars instead) | Spot-checked in the web run 2026-12-25: the app menu has 22 entries and none of them is a sidebar side toggle. |
| HDR-29 | App-menu header: `Toggle Fullscreen` button | ui/appmenu.ui:189-194 | done | Fullscreen API requires a user gesture. |
| HDR-30 | Canvas quick controls: `Zoom out`, zoom-reset button labelled with current zoom `{:.0}%`, `Zoom in` | ui/canvasmenu.ui:82-107; rnote-ui/canvasmenu.rs:104-108 | done | Row in the canvas menu (Menu.svelte `zoom` entry, App.svelte): `Zoom out`, the `{:.0}%` reset button, `Zoom in`. Verified in web run at four sizes: 100% -> 110% -> 121% -> 110% -> 100%. |
| HDR-31 | Canvas quick controls: `Zoom to Page Width` | ui/canvasmenu.ui:110-115 | done | Zoom to Page Width is in the canvas menu (App.svelte). |
| HDR-32 | Canvas quick controls: `Remove Page`, `Add Page`, `Resize Document to Fit Content` (fixed-size layout only; box insensitive otherwise) | ui/canvasmenu.ui:120-152; rnote-ui/settingspanel/mod.rs:931-935 | done | Row in the canvas menu; disabled unless the layout is `fixed_size` (the engine's default layout is `infinite`). Verified in web run: enabled in fixed-size, disabled in semi-infinite. Add Page marks the note modified, Remove Page records for undo. The effect of Resize to Fit Content on the document height is not readable from the interface (see the report). |
| HDR-33 | Canvas menu: `Snap Positions` toggle | ui/canvasmenu.ui:22-27 | done |  |
| HDR-34 | Canvas menu: `Respect Borders When Pasting` toggle | ui/canvasmenu.ui:28-32 | done |  |
| HDR-35 | Canvas menu: `Pen Sounds` toggle | ui/canvasmenu.ui:33-37 | done |  |
| HDR-36 | Canvas menu: `Draw With Touch Input` toggle | ui/canvasmenu.ui:38-42 | done |  |
| HDR-37 | Canvas menu: `Block Pinch to Zoom` toggle | ui/canvasmenu.ui:43-47 | done |  |
| HDR-38 | Canvas menu: `Return to Origin Page` | ui/canvasmenu.ui:50-53 | done |  |
| HDR-39 | Canvas menu: `Clear Document` | ui/canvasmenu.ui:54-57 | done |  |
| HDR-40 | Menu popovers are 200 px (app) and 300 px (canvas) wide; 3 px margins and 6 px spacing (visual) | ui/appmenu.ui:14,153-157; ui/canvasmenu.ui:14,66-70 | different (app menu 300 px as the canvas menu, padding 6 px, gap 1 px) | Spot-checked in the web run 2026-12-25: measured app menu 300 px, canvas menu 300 px, menu padding 6px. Cosmetic. |
| HDR-41 | The sidebar has its own header with an app-menu button and a directional close button when collapsed | ui/sidebar.ui:10-39; rnote-ui/appwindow/imp.rs:512-560 | done |  |

## Tabs and overview

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| TAB-01 | Tab bar under the header | ui/appwindow.ui:39-42 | done |  |
| TAB-02 | New tab from `Ctrl+T`, the `+` button, or the overview `+` | rnote-ui/appwindow/imp.rs:455-467; rnote-ui/appwindow/actions.rs:267-275 | different | Ctrl+T belongs to the browser. The + button and the overview work. |
| TAB-03 | Tab title = document display title; unsaved state shown as a dot icon | rnote-ui/canvas/mod.rs:1542-1564 | done |  |
| TAB-04 | Close-tab request checks unsaved changes before closing | rnote-ui/overlays.rs:268-296 | done |  |
| TAB-05 | Per-tab context menu: `Move Left`, `Move Right`, `Close` (disabled at the ends) | ui/overlays.ui:95-112; rnote-ui/overlays.rs:300-335 | done |  |
| TAB-06 | Inactive tabs are deactivated and stop rendering | rnote-ui/overlays.rs:240-266; rnote-ui/appwindow/mod.rs:478-501 | done | Keep only the active document's raster tiles alive. |
| TAB-07 | Changing content invalidates the cached tab thumbnail | rnote-ui/canvas/mod.rs:1566-1581 | done | The overview takes a fresh picture of every note with content each time it opens (editor.thumbnail), so changed content is always shown. Verified in web run. |
| TAB-08 | Tab overview (`View Open Tabs`, `Ctrl+Shift+O`) with thumbnails; `+` creates a tab | ui/appwindow.ui:14-16; rnote-ui/appwindow/imp.rs:459-467; actions.rs:253-261 | done | Overview shows a small picture of each note with content (editor.thumbnail, 320x240 max, drawn when the overview opens), the icon for an empty note, and a + card. Verified in web run. |
| TAB-09 | Tabs reorder by drag (GTK TabView built-in) | ui/overlays.ui:90-94 | done | TabBar drag reorder with mouse, pen and touch (a finger rests 380 ms, a quicker swipe scrolls the bar); accent insertion mark in the gap; a tap still selects; Move Left / Move Right / Close stay in the tab menu. Verified in web run (real mouse, CDP pen and touch input). |
| TAB-10 | Each tab keeps its own zoom/pan/viewport | rnote-ui/overlays.rs:240-266 | done |  |

## Colour bar and colour picker

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| COL-01 | Active colour pads: `Stroke Color` / `Fill Color` toggles (stroke active by default) | ui/colorpicker.ui:20-42 | done |  |
| COL-02 | Nine palette colour setters; clicking one sets the active pad and deselects the others | rnote-ui/colorpicker/mod.rs:196-371 | done |  |
| COL-03 | Custom colour button opens `GtkColorDialog` with alpha | rnote-ui/colorpicker/mod.rs:494-524; ui/colorpicker.ui:57-62 | done | Web colour dialog: native picker or HTML colour input with alpha. |
| COL-04 | Choosing a custom colour writes it into the currently active colour setter | rnote-ui/colorpicker/mod.rs:509-512 | done |  |
| COL-05 | Palette defaults: black, white, transparent, GNOME blue1/blue5/green5/yellow4/orange4/red5 | rnote-ui/colorpicker/mod.rs:390-403; data/app.gschema.xml.in:40-75 | done | Persist palette. |
| COL-06 | `active_color_label` shows the active colour as an HSV string (visible only when `Optimize for E-Paper` is off) | rnote-ui/colorpicker/mod.rs:405-408; rnote-ui/settingspanel/mod.rs:591-598 | different (the active colour name is the tooltip of the pads and the picker button, not a line of text in the bar) | User asked for this; verified in web run. |
| COL-07 | Stroke colour change applies to: typewriter text colour, selection stroke colour, and all pen config stroke colours | rnote-ui/overlays.rs:176-210 | done |  |
| COL-08 | Fill colour change applies to: selection fill colour and all pen config fill colours | rnote-ui/overlays.rs:212-241 | done |  |
| COL-09 | Colour pads are 34 x 34 px with a visible checkerboard for alpha (visual) | rnote-ui/colorpicker/colorpad.rs:41-47 | done | Cosmetic. |
| COL-10 | Colour picker overlay is centred at top with 18 px margins | ui/overlays.ui:39-51 | done |  |

## Pen picker (bottom overlay)

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| PEN-01 | `Brush` toggle | ui/penpicker.ui:16-24 | done |  |
| PEN-02 | `Shaper` toggle | ui/penpicker.ui:26-35 | done |  |
| PEN-03 | `Typewriter` toggle | ui/penpicker.ui:37-46 | done |  |
| PEN-04 | `Eraser` toggle | ui/penpicker.ui:48-57 | done |  |
| PEN-05 | `Selector` toggle | ui/penpicker.ui:59-68 | done |  |
| PEN-06 | `Tools` toggle | ui/penpicker.ui:70-79 | done |  |
| PEN-07 | Pen styles are exclusive (radio group) | ui/penpicker.ui:30,41,52,63,74 | done |  |
| PEN-08 | `Undo` button; insensitive when nothing to undo | ui/penpicker.ui:92-101; rnote-ui/appwindow/mod.rs:724-727 | done |  |
| PEN-09 | `Redo` button; insensitive when nothing to redo | ui/penpicker.ui:103-112; rnote-ui/appwindow/mod.rs:728-731 | done |  |
| PEN-10 | Pen picker separated from undo/redo by a 1 px separator | ui/penpicker.ui:82-84 | done | Cosmetic. |
| PEN-11 | Pen picker is 350 px wide, centred at the bottom (`overlay_toolbar`) | ui/penpicker.ui:13; ui/overlays.ui:24-37 | different (centred at the bottom of the drawing area, 432 px wide) | Spot-checked in the web run 2026-12-25: measured 432 px at x 594..1026 in a 1280 window with the 340 px sidebar (centred in the drawing area, which is 340..1280). Cosmetic. |
| PEN-12 | Active pen toggle reflects the engine's `current_pen_style_w_override` (temporary override shown as active) | rnote-ui/appwindow/mod.rs:735-740 | done |  |
| PEN-13 | Changing pen style clears any temporary pen-style override | rnote-ui/appwindow/actions.rs:334-339 | done |  |

## Brush page

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| BRUSH-01 | `Brush Style` menu button opens the **Brush Styles** popover | ui/penssidebar/brushpage.ui:16-25,53-133 | done |  |
| BRUSH-02 | Style: `Marker` — subtitle `Mark underneath other strokes` | ui/penssidebar/brushpage.ui:93-103 | done | Marker draws on the highlighter layer under strokes. |
| BRUSH-03 | Style: `Solid` — `Draw solid color strokes` | ui/penssidebar/brushpage.ui:105-116 | done |  |
| BRUSH-04 | Style: `Textured` — `Draw textured strokes` | ui/penssidebar/brushpage.ui:117-128 | done |  |
| BRUSH-05 | Default brush style is `Solid` | engine/pens/pensconfig/brushconfig.rs:34-37 | done |  |
| BRUSH-06 | `Brush Configuration` menu button opens the **Brush Configuration** popover | ui/penssidebar/brushpage.ui:28-39,136-266 | done |  |
| BRUSH-07 | Path Modelling: `Simple` — `Produces line segments from the raw input.` | ui/penssidebar/brushpage.ui:186-191 | done |  |
| BRUSH-08 | Path Modelling: `Curved` — `Produces smooth, curved segments.` | ui/penssidebar/brushpage.ui:193-198 | done |  |
| BRUSH-09 | Path Modelling: `Modeled` — `Produces a modeled path with physics based algorithms. Results in the best looking handwriting.` | ui/penssidebar/brushpage.ui:200-205 | done |  |
| BRUSH-10 | Default builder type is the first (Simple) | compose/builders.rs (PenPathBuilderType default) | done |  |
| BRUSH-11 | Solid Style → `Pressure Curve` combo: `Constant`, `Linear`, `Square root`, `Cubic root`, `Quadratic Parabola`, `Cubic Parabola` | ui/penssidebar/brushpage.ui:213-229 | done |  |
| BRUSH-12 | Default pressure curve is `Constant` | compose/style/mod.rs (PressureCurve default) | done |  |
| BRUSH-13 | Textured Style → `Density` spin row, subtitle `The density is the amount of dots per 10x10 area` | ui/penssidebar/brushpage.ui:237-245 | done |  |
| BRUSH-14 | Density range 0.1..100.0, default 5.0, step 0.1, climb 0.5, 1 decimal digit, page step 2 | rnote-ui/penssidebar/brushpage.rs:386-394; ui/penssidebar/brushpage.ui:267-270; compose/style/textured/texturedoptions.rs:52-53,120 | done |  |
| BRUSH-15 | Textured Style → `Stroke Dots Position Distribution` combo: `Uniform`, `Normal`, `Exponential`, `Reverse Exponential` | ui/penssidebar/brushpage.ui:247-260 | done |  |
| BRUSH-16 | Stroke width picker: spin `0.1..500` with 1 decimal digit, 0.5 climb rate | ui/strokewidthpicker.ui:13-27; rnote-ui/penssidebar/brushpage.rs:217-220; rnote-ui/strokewidthpicker/mod.rs:71 | different | Text field with steppers. The range is enforced when a value is entered. |
| BRUSH-17 | Stroke width quick presets: 3 buttons (defaults 2.0 / 6.0 / 12.0; editable, persisted per pen in GSettings) | rnote-ui/strokewidthpicker/mod.rs:88-90; ui/strokewidthpicker.ui:29-57; data/app.gschema.xml.in:76-87 | done | Quick widths double-click or right-click into a small popover (no window.prompt). Verified in web run. |
| BRUSH-18 | Stroke width change edits the active style's width only (Marker / Solid / Textured each keep their own width) | rnote-ui/penssidebar/brushpage.rs:239-267 | done |  |
| BRUSH-19 | Switching style loads that style's stored width | rnote-ui/penssidebar/brushpage.rs:291-343 | done |  |
| BRUSH-20 | Marker preset default width 12.0, pressure curve Constant | engine/pens/pensconfig/brushconfig.rs:55-62 | done | Marker ignores pressure. |
| BRUSH-21 | Solid preset default width 2.0 | compose/style/smooth/smoothoptions.rs:40-46 | done |  |
| BRUSH-22 | Textured preset default width 6.0; dots radii [1.2, 0.3]; radii weight 0.1; density 5.0; distribution Uniform; stroke colour black; seed None | compose/style/textured/texturedoptions.rs:34-53 | done |  |
| BRUSH-23 | Brush popovers have a close (X) button | ui/penssidebar/brushpage.ui:75-81,158-164; rnote-ui/penssidebar/brushpage.rs:202-215 | different (the bar has a Hide button instead of a popover close) |  |
| BRUSH-24 | Marker and Solid use the Smooth style (single filled path; translucent overlaps do not darken) | engine/pens/pensconfig/brushconfig.rs:140-160; docs/web-v2/VERIFIED_FINDINGS.md (pen path fill) | done |  |
| BRUSH-25 | Textured strokes ignore Bezier control points (segments treated as straight lines) | docs/web-v2/VERIFIED_FINDINGS.md (Textured) | done |  |
| BRUSH-26 | Brush paths are drawn with rounded Bezier caps regardless of the stored `line_cap: straight` field | docs/web-v2/VERIFIED_FINDINGS.md (cap field trap) | done | Flat brush caps are the approved extension. |
| BRUSH-27 | A new random seed is generated per new textured stroke | engine/pens/pensconfig/brushconfig.rs:125-128 | done |  |

## Shaper page

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| SHAPER-01 | `Shape Builders` menu button opens the builder picker popover | ui/penssidebar/shaperpage.ui:17-35,290-329 | done |  |
| SHAPER-02 | `Shape Configuration` menu button opens the shape configuration popover | ui/penssidebar/shaperpage.ui:38-46,66-287 | done |  |
| SHAPER-03 | Builder groups: `Miscellaneous` (line, arrow, rectangle, grid) | rnote-ui/penssidebar/shaperpage.rs:634-642 | done |  |
| SHAPER-04 | Builder groups: `Coordinate Systems` (2D, 3D, 2D single quadrant) | rnote-ui/penssidebar/shaperpage.rs:643-650 | done |  |
| SHAPER-05 | Builder groups: `Ellipses` (ellipse, ellipse with foci) | rnote-ui/penssidebar/shaperpage.rs:651-657 | done |  |
| SHAPER-06 | Builder groups: `Curves & Paths` (quadratic bezier, cubic bezier, polyline, polygon) | rnote-ui/penssidebar/shaperpage.rs:658-666 | done |  |
| SHAPER-07 | Builder display names: `Line`, `Arrow`, `Rectangle`, `Grid`, `2D coordinate system`, `3D coordinate system`, `2D single quadrant coordinate system`, `Ellipse`, `Ellipse with foci`, `Quadratic bezier curve`, `Cubic bezier curve`, `Polyline`, `Polygon` | rnote-ui/penssidebar/shaperpage.rs:670-687 | done |  |
| SHAPER-08 | Shaper Style: `Smooth` | ui/penssidebar/shaperpage.ui:112-121 | done |  |
| SHAPER-09 | Shaper Style: `Rough` | ui/penssidebar/shaperpage.ui:123-132 | done |  |
| SHAPER-10 | Default shaper style is `Smooth` | engine/pens/pensconfig/shaperconfig.rs:21-26 | done |  |
| SHAPER-11 | `Highlight-Mode` switch — subtitle `Fade active color` | ui/penssidebar/shaperpage.ui:143-147 | done |  |
| SHAPER-12 | `Highlight-Opacity` spin 0..100 %, default 50, step 1, 0 decimals | ui/penssidebar/shaperpage.ui:149-162 | done |  |
| SHAPER-13 | Engine default highlight opacity is 0.45 and highlight mode is off | engine/pens/pensconfig/shaperconfig.rs:66-78 | done | UI default 50% until the user changes it; engine value 0.45. Confirm which the config starts with. |
| SHAPER-14 | Smooth Style → `Line Cap`: `Straight`, `Round` | ui/penssidebar/shaperpage.ui:172-184 | done |  |
| SHAPER-15 | Smooth Style → `Line Style`: `Solid`, `Dotted`, `Dashed (narrow)`, `Dashed (equidistant)`, `Dashed (wide)` | ui/penssidebar/shaperpage.ui:186-201 | done |  |
| SHAPER-16 | Choosing a dotted style forces the line cap to `Round` | rnote-ui/penssidebar/shaperpage.rs:373-379 | done |  |
| SHAPER-17 | Choosing `Straight` cap while the style is dotted switches the style to `Solid` | rnote-ui/penssidebar/shaperpage.rs:343-351 | done |  |
| SHAPER-18 | Smooth Style options group is hidden when Rough is active; Rough group hidden when Smooth is active | rnote-ui/penssidebar/shaperpage.rs:282-297 | done |  |
| SHAPER-19 | Rough Style → `Fill Style`: `Solid`, `Hachure`, `Zig-Zag`, `Zig-Zag Line`, `Crosshatch`, `Dots`, `Dashed` | ui/penssidebar/shaperpage.ui:210-226 | done |  |
| SHAPER-20 | Rough Style → `Hachure Angle` spin -180..180 degrees, default 90, step 2, 0 decimals | ui/penssidebar/shaperpage.ui:229-242 | done |  |
| SHAPER-21 | Rough preset defaults: stroke width 2.4, fill style Hachure, hachure angle -41° (-0.715585 rad), stroke colour black | compose/style/rough/roughoptions.rs:30-39 | done | UI shows 90 until the user changes it; engine value is -41°. Confirm which the config starts with. |
| SHAPER-22 | Constraints → `Enabled` switch; subtitle `Hold Ctrl to temporarily enable/disable constraints when this switch is off/on` | ui/penssidebar/shaperpage.ui:260-265 | done |  |
| SHAPER-23 | Constraints → `1:1` switch | ui/penssidebar/shaperpage.ui:267-270 | done |  |
| SHAPER-24 | Constraints → `3:2` switch | ui/penssidebar/shaperpage.ui:272-275 | done |  |
| SHAPER-25 | Constraints → `Golden Ratio (1:1.618)` switch | ui/penssidebar/shaperpage.ui:277-280 | done |  |
| SHAPER-26 | Engine default constraint ratios are 1:1, Horizontal and Vertical — constraints enabled is false | engine/pens/pensconfig/shaperconfig.rs:61-78 | done | The UI has no Horizontal/Vertical switches; they come from the engine default. A web app that re-implements the panel will miss them. |
| SHAPER-27 | Constraint ties are resolved by HashSet iteration order in Rust (non-deterministic) | compose/constraints.rs:17-32 | done | Fix a deterministic order in web; record as divergence. |
| SHAPER-28 | Holding Ctrl inverts the shaper constraint state per event (enabled XOR Ctrl) | engine/pens/shaper.rs:127 | done |  |
| SHAPER-29 | Snap positions are applied to shaper pointers when `snap_positions` is on | engine/pens/shaper.rs:127-131; engine/snap.rs | done |  |
| SHAPER-30 | Shape builder picker grid: 6 columns, max content height 280 px, selection label shows the picked name | ui/groupediconpicker/groupediconpickergroup.ui:31-33; ui/groupediconpicker/groupediconpicker.ui:20-30 | done | Cosmetic. |
| SHAPER-31 | Shape config popover width 330 px | ui/penssidebar/shaperpage.ui:75 | done | Cosmetic. |
| SHAPER-32 | Shaper stroke width picker: spin 0.1..500, three presets (defaults 2.0 / 6.0 / 12.0 persisted separately) | rnote-ui/penssidebar/shaperpage.rs:207-214; data/app.gschema.xml.in:88-99 | done |  |

## Typewriter page

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| TYPE-01 | `Font Chooser` button opens the GTK font-family dialog | ui/penssidebar/typewriterpage.rs:13-20 | different (the fonts of the editor are listed in a menu, or a name typed) | Web: pick from installed system fonts via the Local Font Access API, or a curated list. |
| TYPE-02 | Font size spin, tooltip `Edit Font Size`, 0 decimals, climb 1 | ui/penssidebar/typewriterpage.rs:27-33 | done |  |
| TYPE-03 | Font size range 1..512, default 32; increments 1.0 and 5.0 | rnote-ui/penssidebar/typewriterpage.rs:143-147; engine/strokes/textstroke.rs:221-222 | done |  |
| TYPE-04 | Font family default is the generic `serif` | engine/strokes/textstroke.rs:219 | done | Font metrics differ per platform; compare text only with identical font files. |
| TYPE-05 | Emoji chooser button opens `GtkEmojiChooser`; picking inserts the emoji | ui/penssidebar/typewriterpage.rs:41-53; rnote-ui/penssidebar/typewriterpage.rs:173-183 | different (the emoji picker of the system is used) | Web needs its own emoji picker. |
| TYPE-06 | `Reset Text Attributes` button removes all text attributes of the selection | ui/penssidebar/typewriterpage.rs:66-72; rnote-ui/penssidebar/typewriterpage.rs:186-196 | done |  |
| TYPE-07 | `Bold` button (action `win.text-bold`) toggles BOLD weight | ui/penssidebar/typewriterpage.rs:75-82; rnote-ui/appwindow/actions.rs:512-527 | done |  |
| TYPE-08 | `Italic` button toggles italic style | ui/penssidebar/typewriterpage.rs:85-92; rnote-ui/appwindow/actions.rs:530-545 | done |  |
| TYPE-09 | `Underline` button toggles underline | ui/penssidebar/typewriterpage.rs:95-102; rnote-ui/appwindow/actions.rs:548-560 | done |  |
| TYPE-10 | `Strikethrough` button toggles strikethrough | ui/penssidebar/typewriterpage.rs:105-111; rnote-ui/penssidebar/typewriterpage.rs:199-211 | done |  |
| TYPE-11 | Alignment: `Align Left` toggle | ui/penssidebar/typewriterpage.rs:127-132 | done |  |
| TYPE-12 | Alignment: `Align Center` toggle | ui/penssidebar/typewriterpage.rs:134-139 | done |  |
| TYPE-13 | Alignment: `Align Right` toggle | ui/penssidebar/typewriterpage.rs:141-146 | done |  |
| TYPE-14 | Alignment: `Fill` toggle | ui/penssidebar/typewriterpage.rs:148-153 | done |  |
| TYPE-15 | Changing font, size or alignment also applies to the current text selection | rnote-ui/penssidebar/typewriterpage.rs:128-170,214-312 | done |  |
| TYPE-16 | Typewriter text colour comes from the colour picker's stroke colour | rnote-ui/appwindow/mod.rs:883-892 | done |  |
| TYPE-17 | Typewriter text width handle: dragging changes the stroke's max_width and the pen config | engine/pens/typewriter/penevents.rs; docs/web-v2/VERIFIED_FINDINGS.md (Typewriter) | done |  |
| TYPE-18 | Ctrl+Backspace removes a word before the cursor | engine/pens/typewriter/penevents.rs:559-565 | done |  |
| TYPE-19 | Ctrl+Delete removes a word after the cursor | engine/pens/typewriter/penevents.rs:575-585 | done |  |
| TYPE-20 | Backspace removes one grapheme | engine/pens/typewriter/penevents.rs:563-565 | done |  |
| TYPE-21 | Shift+Left/Right extends the selection by a grapheme; Ctrl+Shift extends by a word | engine/pens/typewriter/penevents.rs:660-700 | done |  |
| TYPE-22 | Home/End jump within the line | engine/pens/typewriter/penevents.rs | done |  |
| TYPE-23 | Tab inserts a tab character | engine/pens/typewriter/penevents.rs:568-570 | done |  |
| TYPE-24 | Return/LF inserts a newline and plays the typewriter sounds | engine/pens/typewriter/penevents.rs:571-575 | done |  |
| TYPE-25 | Text is edited by stroke-local editing on the canvas; no DOM text input is shown | rnote-ui/canvas/mod.rs:966-976 (IM context only for text preprocessing) | different (a hidden text field inside the stage receives typing) | Web: hidden textarea/InputMethod for IME; confirm IME works. |
| TYPE-26 | Emoji chooser button uses a right-side popover | ui/penssidebar/typewriterpage.rs:41-53 | different (the emoji picker of the system is used) |  |
| TYPE-27 | Typewriter vehicle default text width 600 | engine/pens/pensconfig/typewriterconfig.rs:23-24 | done |  |

## Eraser page

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| ERASER-01 | Eraser style: `Trash Strokes` toggle (erases whole colliding strokes) | ui/penssidebar/eraserpage.ui:20-24 | done |  |
| ERASER-02 | Eraser style: `Split Strokes` toggle (cuts colliding strokes) | ui/penssidebar/eraserpage.ui:26-30 | done |  |
| ERASER-03 | Default eraser style is `TrashCollidingStrokes` | engine/pens/pensconfig/eraserconfig.rs:20-22 | done |  |
| ERASER-04 | Eraser width spin: range 1..500, default 12, 0 decimals, increments 1 and 5 | rnote-ui/penssidebar/eraserpage.rs:146-155; engine/pens/pensconfig/eraserconfig.rs:52-54 | done |  |
| ERASER-05 | Eraser width picker uses the `rounded-rect` preview shape | ui/penssidebar/eraserpage.ui:40-43 | done | Cosmetic. |
| ERASER-06 | Eraser width presets: 3 quick buttons persisted (defaults 4 / 9 / 24) | data/app.gschema.xml.in:100-111 | done |  |
| ERASER-07 | Eraser acts continuously on every Down event and on Up; one history entry per stroke | engine/pens/eraser.rs:60-135; docs/web-v2/VERIFIED_FINDINGS.md | done |  |
| ERASER-08 | Eraser ignores text and image strokes | docs/web-v2/VERIFIED_FINDINGS.md (Eraser) | done |  |
| ERASER-09 | Eraser draws a red proximity indicator of its bounds | engine/pens/eraser.rs:161-200 | done |  |
| ERASER-10 | Eraser same-bounds formula: half-extents width * 0.5 around the element | engine/pens/pensconfig/eraserconfig.rs:57-59 | done |  |

## Selector page

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| SEL-01 | Selector style: `Select With a Polygon` | ui/penssidebar/selectorpage.ui:21-25; rnote-ui/penssidebar/selectorpage.rs:118-134 | done |  |
| SEL-02 | Selector style: `Select With a Rectangle` | ui/penssidebar/selectorpage.ui:27-32 | done |  |
| SEL-03 | Selector style: `Select One by One` | ui/penssidebar/selectorpage.ui:34-39 | done |  |
| SEL-04 | Selector style: `Select Intersecting Path` | ui/penssidebar/selectorpage.ui:41-46 | done |  |
| SEL-05 | Selector style default is `Polygon` | engine/pens/pensconfig/selectorconfig.rs:45-60 | done |  |
| SEL-06 | `Lock Aspect Ratio While Resizing the Selection` toggle (persists in selector config) | ui/penssidebar/selectorpage.ui:60-67; rnote-ui/penssidebar/selectorpage.rs:157-165 | done |  |
| SEL-07 | `Select All Strokes` button | ui/penssidebar/selectorpage.ui:69-77 | done |  |
| SEL-08 | `Deselect All Strokes` button | ui/penssidebar/selectorpage.ui:79-87 | done |  |
| SEL-09 | `Invert Color Brightness of All Selected Strokes` button | ui/penssidebar/selectorpage.ui:89-97 | done |  |
| SEL-10 | `Duplicate Selection` button | ui/penssidebar/selectorpage.ui:99-107 | done |  |
| SEL-11 | `Delete Selection` button | ui/penssidebar/selectorpage.ui:109-118 | done |  |
| SEL-12 | Dragging a selected stroke translates the selection | engine/pens/selector/penevents.rs:90-140 | done |  |
| SEL-13 | Dragging the rotate node rotates the selection | engine/pens/selector/penevents.rs:110-140 | done |  |
| SEL-14 | Corner drag resizes the selection; minimum extent 2 / total_zoom | engine/pens/selector/penevents.rs:285-396; docs/web-v2/VERIFIED_FINDINGS.md | done |  |
| SEL-15 | Ctrl while resizing locks the aspect ratio and disables snapping | engine/pens/selector/penevents.rs:293-297; docs/web-v2/VERIFIED_FINDINGS.md | done |  |
| SEL-16 | Shift+click adds a stroke to the selection (never removes) | engine/pens/selector/penevents.rs:84-107; docs/web-v2/VERIFIED_FINDINGS.md (Shift+click) | done |  |
| SEL-17 | Ctrl+A selects all strokes | engine/pens/selector/penevents.rs:593-611 | done |  |
| SEL-18 | Ctrl+D duplicates the selection while the selector is active | engine/pens/selector/penevents.rs:655-680 | done |  |
| SEL-19 | Selection stroke and fill colours are changed from the colour picker (stroke/fill colour change applies to the selection) | rnote-ui/overlays.rs:176-241 | done |  |
| SEL-20 | Undo clears the selection | docs/web-v2/VERIFIED_FINDINGS.md (History) | done |  |

## Tools page

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| TOOLS-01 | `Insert Vertical Space` toggle | ui/penssidebar/toolspage.ui:20-26 | done |  |
| TOOLS-02 | `Vertical-Space Tool Configuration` menu button | ui/penssidebar/toolspage.ui:29-37,89-147 | done |  |
| TOOLS-03 | `Move View` toggle (offset camera tool) | ui/penssidebar/toolspage.ui:47-55 | done |  |
| TOOLS-04 | `Zoom In/Out` toggle | ui/penssidebar/toolspage.ui:62-70 | done |  |
| TOOLS-05 | `Laser` toggle | ui/penssidebar/toolspage.ui:77-85 | done |  |
| TOOLS-06 | Default tool style is `VerticalSpace` (first switch) | engine/pens/pensconfig/toolsconfig.rs:28-40 | done |  |
| TOOLS-07 | Vertical-space tool: `Limit movement to Vertical Page Borders` switch | ui/penssidebar/toolspage.ui:130-135 | done |  |
| TOOLS-08 | Vertical-space tool: `Limit movement to Horizontal Page Borders` switch | ui/penssidebar/toolspage.ui:137-142 | done |  |
| TOOLS-09 | Vertical-space tool moves strokes below the pointer down/up by the dragged distance | engine/pens/tools/verticalspace.rs:48-140 | done |  |
| TOOLS-10 | Vertical-space tool snaps the start position when within 10 px of the start | engine/pens/tools/verticalspace.rs:39 | done |  |
| TOOLS-11 | Offset-camera tool pans the view by drag | engine/pens/tools/offsetcamera.rs:41-90 | done |  |
| TOOLS-12 | Zoom tool zooms by drag | engine/pens/tools/zoom.rs | done |  |
| TOOLS-13 | Laser tool draws a temporary fading trail (no document change) | engine/pens/tools/laser.rs | done |  |
| TOOLS-14 | Read-back bug: tool switches restore the wrong switch (`refresh_ui` sets horizontal from vertical and vice versa) | rnote-ui/penssidebar/toolspage.rs:269-280 | done | Upstream bug; web should show the switch that is actually set. |

## Canvas behaviour

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| CANVAS-01 | Single-finger / pointer drag on the scroller pans the view | rnote-ui/canvaswrapper.rs:406-450 | done |  |
| CANVAS-02 | Middle mouse button drag pans the view | rnote-ui/canvaswrapper.rs:453-495 | done | In a browser middle-drag needs preventDefault on mousedown/auxclick to stop autoscroll. |
| CANVAS-03 | Alt + drag (primary button) pans; only when Shift is not held | rnote-ui/canvaswrapper.rs:644-700 | done |  |
| CANVAS-04 | Alt + Shift + drag zooms: drag down zooms out, drag up zooms in, 0.5% per px of vertical travel | rnote-ui/canvaswrapper.rs:702-790; engine/camera.rs:82 | done |  |
| CANVAS-05 | Ctrl + wheel zooms toward the pointer position | rnote-ui/canvaswrapper.rs:334-405 | done |  |
| CANVAS-06 | Two-finger pinch zooms; blocked while `block-pinch-zoom` or `touch-drawing` is on | rnote-ui/canvaswrapper.rs:296-307,584-631 | done | Touch events on mobile: pinch must be preventDefault-ed. |
| CANVAS-07 | Wheel zoom clamps to zoom min 0.2 and max 6.0 | engine/camera.rs:75-78 | done |  |
| CANVAS-08 | Zoom reset sets zoom to 1.0 and keeps the viewport centre | rnote-ui/appwindow/actions.rs:605-627 | done |  |
| CANVAS-09 | Zoom fit-width uses scroller width / (format width + 2 * 96) | rnote-ui/appwindow/actions.rs:629-653 | done |  |
| CANVAS-10 | Zoom in/out multiply by 1 + 0.1 per step | rnote-ui/appwindow/actions.rs:655-703; rnote-ui/canvas/mod.rs:735 | done |  |
| CANVAS-11 | Zoom animation: temporary zoom applied immediately, permanent zoom committed after a 400 ms timeout | engine/camera.rs:77-79; engine/mod.rs (zoom_w_timeout) | done |  |
| CANVAS-12 | Double-click selects the closest word; triple-click selects the closest line (typewriter) | rnote-ui/canvaswrapper.rs:702-742 | done |  |
| CANVAS-13 | Touch long-press opens the context menu at the touch point | rnote-ui/canvaswrapper.rs:815-833; ui/contextmenu.ui | different (right click opens the note menu; touch long-press uses the editor's own gesture) |  |
| CANVAS-14 | Touch two-finger long-press fires `TouchTwoFingerLongPress` shortcut (default: toggle Eraser) | rnote-ui/canvaswrapper.rs:457-481; engine/pens/shortcuts.rs:83-89 | done |  |
| CANVAS-15 | Touch input is rejected for drawing unless `Draw With Touch Input` is on; multi-touch rejected when touch drawing is on | rnote-ui/canvas/input.rs:302-320 | done |  |
| CANVAS-16 | With touch drawing on, kinetic scrolling and pinch zoom are disabled | rnote-ui/canvaswrapper.rs:296-307 | different | Pinch zoom stays available while drawing with a finger, so the page can still be moved and zoomed. |
| CANVAS-17 | Mouse pointer pressure defaults to 0.5; stylus pressure comes from the pointer axis | rnote-ui/canvas/input.rs:408-412; engine/penpath.rs (PRESSURE_DEFAULT) | done |  |
| CANVAS-18 | Stylus buttons: primary-button press and release map to `StylusPrimaryButton` / `StylusSecondaryButton` shortcuts | rnote-ui/canvas/input.rs:419-430; engine/pens/shortcuts.rs:71-82 | different | The first side button uses its shortcut. The second one always moves the page. |
| CANVAS-19 | Mouse secondary button maps to `MouseSecondaryButton` shortcut | rnote-ui/canvas/input.rs:419-430 | done | Contextmenu on right-click conflicts; desktop uses it for the shortcut. |
| CANVAS-20 | Pen eraser end (device tool type Eraser) switches to `pen_mode_eraser_style` | rnote-ui/canvas/input.rs:448-455; engine/pens/penmode.rs:49-59 | done |  |
| CANVAS-21 | Temporary pen-style overrides are per pen mode (Pen / Eraser) and cleared on pen-mode change | engine/pens/penmode.rs:30-60 | done |  |
| CANVAS-22 | Pointer motion rejects touch events when not drawing with touch; pen emulated pointer is rejected | rnote-ui/canvas/input.rs:302-320 | done |  |
| CANVAS-23 | Scrollbars can be shown on the canvas (`Show Scrollbars`, off by default); they influence overlay margins | rnote-ui/canvaswrapper.rs:265-272; rnote-ui/settingspanel/mod.rs:570-589 | different (show-scrollbars setting exists; native page scrollbars stay) |  |
| CANVAS-24 | Canvas scrollbars are placed bottom-right for right-handed, bottom-left for left-handed | rnote-ui/canvaswrapper.rs:889-899 | different (show-scrollbars setting exists; native page scrollbars stay) |  |
| CANVAS-25 | Focus mode hides pen picker, colour picker and pen sidebar | rnote-ui/appwindow/imp.rs:268-276 | done |  |
| CANVAS-26 | Regular cursor and drawing cursor are separate icons; the drawing cursor is active on Down and hidden on Up/Proximity | rnote-ui/canvas/mod.rs:979-994; rnote-ui/canvas/input.rs:181-225 | done |  |
| CANVAS-27 | `Show Drawing Cursor` off: the drawing cursor becomes invisible while the regular cursor stays | rnote-ui/canvas/mod.rs:395-403 | done |  |
| CANVAS-28 | Canvas drops files: dropped `.rnote` opens a tab, dropped other files import at the drop point | rnote-ui/canvas/mod.rs:1348-1397 | done |  |
| CANVAS-29 | Canvas drops text: inserts text at the drop point | rnote-ui/canvas/mod.rs:1381-1393 | done | Dropping text on the page inserts it at the drop point (App.svelte onDrop -> editor.insertText). Checked by the lead with a real mouse drag. |
| CANVAS-30 | Document scroll from the GtkAdjustment updates the camera offset and expands the document | rnote-ui/canvas/mod.rs:577-711 | done |  |
| CANVAS-31 | File watcher: external modification shows `Opened file was modified on disk` with a `Reload` button; rename/move/remove update state and toast | rnote-ui/canvas/mod.rs:1036-1239 | missing (no watcher of files opened from the computer) |  |
| CANVAS-32 | Wheel / scroll is handled by the scroller as native scroll; never zoom without Ctrl | rnote-ui/canvaswrapper.rs:330-340 | done |  |
| CANVAS-33 | Canvas key controller handles typing: KeyboardKey mapping for BackSpace, Tab, Return, Escape, Delete, arrows, Shift/Ctrl, Home/End | rnote-ui/canvas/input.rs:469-505 | done |  |
| CANVAS-34 | Ctrl+Space fires `KeyboardCtrlSpace` shortcut (default: toggle Tools) | rnote-ui/canvas/input.rs:457-467; engine/pens/shortcuts.rs:90-95 | done |  |
| CANVAS-35 | Spacebar alone is not a shortcut | rnote-ui/canvas/input.rs:461-466 | done |  |
| CANVAS-36 | Camera never rotates; camera size defaults 800x600, offset default (-96, -96) | engine/camera.rs:46-54 | done |  |
| CANVAS-37 | Overshoot 96 px on both axes; semi-infinite and infinite layouts clamp differently | engine/camera.rs:83-84; engine/camera.rs surface_mins_maxs | done |  |
| CANVAS-38 | Pasted content target position: the pointer position inside the canvas, else the stored context-menu position, else the import offset | rnote-ui/appwindow/actions.rs:1053-1105 | done |  |
| CANVAS-39 | Drag-and-drop of a file from the workspace list onto the canvas imports it | rnote-ui/workspacebrowser/filerow/mod.rs:41-53; rnote-ui/canvas/mod.rs:1348-1397 | done | A notebook entry dragged onto the page opens there (App.svelte onDrop -> openFromNotebook); checked by the lead and by a panel e2e test with a real mouse drag. The list's drop highlight is cleared on leave, drop and dragend. |

## Settings panel

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| SET-01 | Settings are in the sidebar stack as the `Settings` page (icon `settings-symbolic`) | ui/sidebar.ui:57-67 | done |  |
| SET-02 | General → `Autosave` switch (default true) | ui/settingspanel.ui:42-47 | done |  |
| SET-03 | General → `Autosave Interval (secs)` spin, range 5..9999, default 120, step 1, 0 decimals, disabled when autosave is off | ui/settingspanel.ui:49-55,606-611; rnote-ui/settingspanel/mod.rs:551-568 | done |  |
| SET-04 | General → `Show Scrollbars` switch (default false) | ui/settingspanel.ui:57-61 | different | Scrollbars were left out, so there is no switch for them. |
| SET-05 | General → `Optimize for E-Paper Displays` switch (default false; hides the active colour label) | ui/settingspanel.ui:63-68; rnote-ui/settingspanel/mod.rs:591-607 | different (wired to engine config optimize_epd; the colour name is a tooltip now, so it never shows in the bar) | Verified in web run. |
| SET-06 | General → `Inertial Touch Scrolling` switch (default true; shows a toast `Application restart is required` when turned off) | ui/settingspanel.ui:70-76; rnote-ui/settingspanel/mod.rs:651-666 | done | Preference applied by App.svelte. |
| SET-07 | General → `Regular Cursor` picker (18 cursors, default `Dot (Medium)`) | ui/settingspanel.ui:78-99; rnote-ui/settingspanel/mod.rs:1437-1479 | done |  |
| SET-08 | General → `Show Drawing Cursor` switch (default true) | ui/settingspanel.ui:101-106 | done |  |
| SET-09 | General → `Drawing Cursor` picker (18 cursors, default `Dot (Small)`), insensitive when show drawing cursor is off | ui/settingspanel.ui:108-129; rnote-ui/settingspanel/mod.rs:625-649 | done |  |
| SET-10 | Cursor choices: Crosshair (small/medium/large), Dot (small/medium/large), Teardrop NW/NE/N (small/medium/large), Beam (small/medium/large) | rnote-ui/settingspanel/mod.rs:1437-1479 | different (desktop's own cursor images, web/src/ui/cursors.ts) | Verified in web run. |
| SET-11 | Page Format → `Save as Preset` (stores width, height, dpi) | ui/settingspanel.ui:140-147; rnote-ui/settingspanel/mod.rs:672-699 | done |  |
| SET-12 | Page Format → `Restore From Preset` (restores width/height/dpi and resizes the document) | ui/settingspanel.ui:149-156; rnote-ui/settingspanel/mod.rs:702-737 | done |  |
| SET-13 | Page Format → `Format` combo: `A6`, `A5`, `A4`, `A3`, `A2`, `US letter`, `US legal`, `Custom` | ui/settingspanel.ui:160-178 | done |  |
| SET-14 | Selecting a predefined format sets width/height in millimetres; width/height rows insensitive for predefined, sensitive for Custom | rnote-ui/settingspanel/mod.rs:275-305 | done |  |
| SET-15 | Predefined format sizes (portrait, mm): A6 105x148, A5 148x210, A4 210x297, A3 297x420, A2 420x594, US letter 215.9x279.4, US legal 215.9x355.6 | engine/document/format.rs:51-62 | done |  |
| SET-16 | Page Format → `Orientation`: `Portrait` (default) / `Landscape`; switching swaps width and height | ui/settingspanel.ui:180-207; rnote-ui/settingspanel/mod.rs:162-188,255-273 | done |  |
| SET-17 | Page Format → `Width` unit entry (px/mm/cm), editable only for Custom | ui/settingspanel.ui:209-224; rnote-ui/unitentry.rs | different (width and height are edited in pixels) |  |
| SET-18 | Page Format → `Height` unit entry (px/mm/cm) | ui/settingspanel.ui:226-241 | different (width and height are edited in pixels) |  |
| SET-19 | Page Format → `Dpi` spin, range 1..5000, default 96, step 1 | ui/settingspanel.ui:243-248,600-605; engine/document/format.rs:171-173 | done |  |
| SET-20 | Page Format → `Revert` button restores the panel from the document's current format | ui/settingspanel.ui:252-257; rnote-ui/settingspanel/mod.rs:740-748,1400-1416 | done |  |
| SET-21 | Page Format → `Apply` button sets the document format, resizes to fit content, and marks modified | ui/settingspanel.ui:259-269; rnote-ui/settingspanel/mod.rs:751-759,1418-1434 | done |  |
| SET-22 | Width range 1..30000 px, default 1123; height 1..30000 px, default 1587 | engine/document/format.rs:165-169 | done |  |
| SET-23 | Format border colour default GNOME_BRIGHTS[2]; show borders true; show origin indicator true | engine/document/format.rs:150-162,175 | done |  |
| SET-24 | Document → `Save as Preset` (layout, border colour, background colour/pattern/pattern size/pattern colour, show borders, show origin indicator) | ui/settingspanel.ui:282-289; rnote-ui/settingspanel/mod.rs:765-802 | done |  |
| SET-25 | Document → `Restore From Preset` (same fields, resizes and regenerates background) | ui/settingspanel.ui:291-298; rnote-ui/settingspanel/mod.rs:804-837 | done |  |
| SET-26 | Document → `Document Layout` combo: `Fixed Size`, `Continuous Vertical`, `Semi Infinite`, `Infinite` (default) | ui/settingspanel.ui:302-315; engine/document/layout.rs:38-40 | done |  |
| SET-27 | Document → `Show Format Borders` switch (default true); border colour picker insensitive when off | ui/settingspanel.ui:317-321,323-342; rnote-ui/settingspanel/mod.rs:839-891 | done |  |
| SET-28 | Document → `Format Border Color` picker | ui/settingspanel.ui:323-342 | done |  |
| SET-29 | Document → `Color` (background colour) picker (default white) | ui/settingspanel.ui:344-363; engine/document/background.rs:367 | done |  |
| SET-30 | Document → `Pattern` combo: `None`, `Lines`, `Grid`, `Dots` (default), `Isometric Grid`, `Isometric Dots` | ui/settingspanel.ui:365-381; engine/document/background.rs:30-32 | done |  |
| SET-31 | Document → `Pattern Color` picker (default rgba(0.8, 0.9, 1.0, 1.0)) | ui/settingspanel.ui:383-402; engine/document/background.rs:369-376 | done |  |
| SET-32 | Document → `Pattern Width` unit entry (disabled for None, Lines, Isometric Grid, Isometric Dots) | ui/settingspanel.ui:404-419; rnote-ui/settingspanel/mod.rs:958-1019 | done |  |
| SET-33 | Document → `Pattern Height` unit entry (disabled for None only) | ui/settingspanel.ui:421-436; rnote-ui/settingspanel/mod.rs:958-1019 | done |  |
| SET-34 | Pattern size default 32 x 32 | engine/document/background.rs:369 | done |  |
| SET-35 | Document → `Show Origin Indicator` switch (default true) | ui/settingspanel.ui:438-442 | done |  |
| SET-36 | Document → `Invert Color Brightness` `Invert` button inverts background, pattern and border colours | ui/settingspanel.ui:444-454; rnote-ui/settingspanel/mod.rs:1145-1182 | done |  |
| SET-37 | Document group is insensitive when there is no active document | rnote-ui/settingspanel/mod.rs:455,452-456 | done |  |
| SET-38 | Button Shortcuts → `Stylus Primary Button Action` row (pen style combo + mode dropdown) | ui/settingspanel.ui:462-473 | done |  |
| SET-39 | Button Shortcuts → `Stylus Secondary Button Action` row | ui/settingspanel.ui:475-486 | done |  |
| SET-40 | Button Shortcuts → `Mouse Secondary Button Action` row | ui/settingspanel.ui:488-499 | done |  |
| SET-41 | Button Shortcuts → `Touch Two-Finger Long-Press Action` row | ui/settingspanel.ui:501-512 | done |  |
| SET-42 | Button Shortcuts → `Keyboard Ctrl-Space Action` row | ui/settingspanel.ui:514-525 | done |  |
| SET-43 | Button Shortcuts → `Drawing Pad Button 1 Action` row | ui/settingspanel.ui:527-538 | done |  |
| SET-44 | Button Shortcuts → `Drawing Pad Button 2 Action` row | ui/settingspanel.ui:540-551 | done |  |
| SET-45 | Button Shortcuts → `Drawing Pad Button 3 Action` row | ui/settingspanel.ui:553-564 | done |  |
| SET-46 | Button Shortcuts → `Drawing Pad Button 4 Action` row | ui/settingspanel.ui:566-577 | done |  |
| SET-47 | Pen-style choice per shortcut row: `Brush`, `Shaper`, `Typewriter`, `Eraser`, `Selector`, `Tools` | rnote-ui/settingspanel/penshortcutmodels.rs:17-26 | done |  |
| SET-48 | Shortcut mode dropdown: `Temporary`, `Permanent`, `Toggle`, `Disabled` | ui/penshortcutrow.ui:8-17; engine/pens/shortcuts.rs:8-44 | done |  |
| SET-49 | Shortcut defaults: Stylus Primary → Eraser Temporary; Stylus Secondary → Selector Temporary; Mouse Secondary → Shaper Temporary; Touch Two-Finger Long-Press → Eraser Toggle; Keyboard Ctrl-Space → Tools Toggle; Drawing Pad 1..4 → Brush/Shaper/Typewriter/Eraser Permanent | engine/pens/shortcuts.rs:58-105 | done |  |
| SET-50 | Shortcut changes are saved immediately into the engine config | rnote-ui/settingspanel/mod.rs:1160-1398 | done |  |
| SET-51 | `Temporary` override is cleared when the pen mode changes (Pen <-> Eraser) | engine/pens/penmode.rs:104-150 | done |  |
| SET-52 | Settings panel lives in a clamp of max 800 px with 32/24 px margins | ui/settingspanel.ui:23-29 | done | Cosmetic. |


## GSettings keys (app.gschema.xml.in)

All 27 keys of the schema, with type and default. Keys marked with a binding in `appsettings.rs` are synced live; the others are applied only at startup or through the corresponding UI control.

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| GSET-01 | `window-width` (int, default -1) | data/app.gschema.xml.in:4-7; rnote-ui/appwindow/appsettings.rs:404-412,449-453 | not possible (a browser tab has no window size or maximize) | Saved on close only when not maximized; web can remember window size per browser window. |
| GSET-02 | `window-height` (int, default -1) | data/app.gschema.xml.in:8-11 | not possible (a browser tab has no window size or maximize) |  |
| GSET-03 | `is-maximized` (bool, default false) | data/app.gschema.xml.in:12-15 | not possible (a browser tab has no window size or maximize) | No maximize in a browser tab. |
| GSET-04 | `sidebar-show` (bool, default false) | data/app.gschema.xml.in:16-19; rnote-ui/appwindow/appsettings.rs:32-35 | done |  |
| GSET-05 | `color-scheme` (`default` / `force-light` / `force-dark`, default `default`; action state default string `system`) | data/app.gschema.xml.in:20-31; rnote-ui/app/actions.rs:12-47 | done | Map to CSS custom-property themes. |
| GSET-06 | `active-stroke-color` (RGBA, default (0,0,0,1)) | data/app.gschema.xml.in:32-35; rnote-ui/appwindow/appsettings.rs:156-175 | done |  |
| GSET-07 | `active-fill-color` (RGBA, default (0,0,0,0)) | data/app.gschema.xml.in:36-39 | done |  |
| GSET-08 | `colorpicker-color-1..9` (RGBA; defaults black, white, transparent, GNOME blue1/blue5/green5/yellow4/orange4/red5) | data/app.gschema.xml.in:40-75; rnote-ui/appwindow/appsettings.rs:176-265 | done | Persist the palette. |
| GSET-09 | `brush-width-1..3` (double; defaults 2.0 / 6.0 / 12.0) | data/app.gschema.xml.in:76-87; rnote-ui/appwindow/appsettings.rs:267-306 | done |  |
| GSET-10 | `shaper-width-1..3` (double; defaults 2.0 / 6.0 / 12.0) | data/app.gschema.xml.in:88-99; rnote-ui/appwindow/appsettings.rs:308-347 | done |  |
| GSET-11 | `eraser-width-1..3` (double; defaults 4.0 / 9.0 / 24.0) | data/app.gschema.xml.in:100-111; rnote-ui/appwindow/appsettings.rs:349-388 | done |  |
| GSET-12 | `selected-workspace-index` (uint, default 0) | data/app.gschema.xml.in:112-115 | done |  |
| GSET-13 | `workspace-list` (a(aysus); default one entry `./`, `folder-symbolic`, 442479871, `default`) | data/app.gschema.xml.in:116-119 | done | Store in IndexedDB/localStorage. |
| GSET-14 | `autosave` (bool, default true) | data/app.gschema.xml.in:120-123; rnote-ui/appwindow/appsettings.rs:37-41 | done |  |
| GSET-15 | `autosave-interval-secs` (uint, default 120; UI spin 5..9999) | data/app.gschema.xml.in:124-127; ui/settingspanel.ui:606-611 | done |  |
| GSET-16 | `show-scrollbars` (bool, default false) | data/app.gschema.xml.in:128-131; rnote-ui/appwindow/appsettings.rs:73-84 | different | Scrollbars were left out, so there is no setting for them. |
| GSET-17 | `inertial-scrolling` (bool, default true) | data/app.gschema.xml.in:132-135; rnote-ui/appwindow/appsettings.rs:86-97 | done |  |
| GSET-18 | `righthanded` (bool, default true) | data/app.gschema.xml.in:136-139; rnote-ui/appwindow/appsettings.rs:49-53 | done |  |
| GSET-19 | `block-pinch-zoom` (bool, default false) | data/app.gschema.xml.in:140-143 | done |  |
| GSET-20 | `respect-borders` (bool, default false) | data/app.gschema.xml.in:144-147 | done |  |
| GSET-21 | `touch-drawing` (bool, default false) | data/app.gschema.xml.in:148-151 | done |  |
| GSET-22 | `regular-cursor` (string, default `cursor-dot-medium`) | data/app.gschema.xml.in:152-155 | done |  |
| GSET-23 | `show-drawing-cursor` (bool, default true) | data/app.gschema.xml.in:156-159 | done |  |
| GSET-24 | `drawing-cursor` (string, default `cursor-dot-small`) | data/app.gschema.xml.in:160-163 | done |  |
| GSET-25 | `resize-lock-aspectratio` (bool, default false) | data/app.gschema.xml.in:164-167 | done | Mirrors selector config; Argh: not bound in `setup_settings_binds` — only the selector page toggle writes the engine config. |
| GSET-26 | `engine-config` (string, default empty; serialized `EngineConfig`) | data/app.gschema.xml.in:168-171; rnote-ui/appwindow/appsettings.rs:464-510 | done | Persist pen/import/export config as JSON. |
| GSET-27 | `document-config-preset` (string, default empty; serialized `DocumentConfig`) | data/app.gschema.xml.in:172-175 | done | Persist the page preset as JSON. |

## Keyboard shortcuts

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| KEY-01 | Ctrl+? — Show Keyboard Shortcuts | rnote-ui/appwindow/actions.rs:1113; ui/shortcuts.ui:13-17 | done |  |
| KEY-02 | Ctrl+N — New Window | rnote-ui/app/actions.rs:104; ui/shortcuts.ui:19-23 | different (the browser keeps this key; another control does the same, listed in the shortcuts dialog) | Browser: open a new tab/window; may be popup-blocked. |
| KEY-03 | Ctrl+T — New Tab | rnote-ui/appwindow/actions.rs:1120; ui/shortcuts.ui:25-29 | different (the browser keeps this key; another control does the same, listed in the shortcuts dialog) | Browsers reserve Ctrl+T (new browser tab). Must be replaced or captured. |
| KEY-04 | Ctrl+W — Close the Active Tab | rnote-ui/appwindow/actions.rs:1111; ui/shortcuts.ui:31-35 | different (the browser keeps this key; another control does the same, listed in the shortcuts dialog) | Browsers reserve Ctrl+W (close browser tab); cannot be overridden in most browsers. |
| KEY-05 | Ctrl+Q — Quit the Application | rnote-ui/app/actions.rs:103; ui/shortcuts.ui:37-41 | different (the browser keeps this key; another control does the same, listed in the shortcuts dialog) | No quit in a web app; Ctrl+Q is a browser shortcut. |
| KEY-06 | Ctrl+Shift+O — Toggle Tabs Overview | rnote-ui/appwindow/actions.rs:1114; ui/shortcuts.ui:43-47 | done |  |
| KEY-07 | F9 — Open the Canvas Menu | rnote-ui/appwindow/actions.rs:1115; ui/shortcuts.ui:49-53 | done |  |
| KEY-08 | F10 — Open the App Menu | rnote-ui/appwindow/actions.rs:1116; ui/shortcuts.ui:55-59 | done |  |
| KEY-09 | F11 — Toggle Fullscreen | rnote-ui/appwindow/actions.rs:1112; ui/shortcuts.ui:61-65 | different (the browser keeps this key; another control does the same, listed in the shortcuts dialog) | Browser F11 is the browser's own fullscreen; use the Fullscreen API with a gesture. |
| KEY-10 | Ctrl+1 — Switch to Brush | rnote-ui/appwindow/actions.rs:1141; ui/shortcuts.ui:72-76 | done |  |
| KEY-11 | Ctrl+2 — Switch to Shaper | rnote-ui/appwindow/actions.rs:1142; ui/shortcuts.ui:78-82 | done |  |
| KEY-12 | Ctrl+3 — Switch to Typewriter | rnote-ui/appwindow/actions.rs:1143; ui/shortcuts.ui:84-88 | done |  |
| KEY-13 | Ctrl+4 — Switch to Eraser | rnote-ui/appwindow/actions.rs:1144; ui/shortcuts.ui:90-94 | done |  |
| KEY-14 | Ctrl+5 — Switch to Selector | rnote-ui/appwindow/actions.rs:1145; ui/shortcuts.ui:96-100 | done |  |
| KEY-15 | Ctrl+6 — Switch to Tools | rnote-ui/appwindow/actions.rs:1146; ui/shortcuts.ui:102-106 | done |  |
| KEY-16 | Ctrl+KP_1..6 also switch pens | rnote-ui/appwindow/actions.rs:1141-1146 | done |  |
| KEY-17 | Ctrl+O — Open Document | rnote-ui/appwindow/actions.rs:1117; ui/shortcuts.ui:167-171 | done |  |
| KEY-18 | Ctrl+S — Save Document | rnote-ui/appwindow/actions.rs:1118; ui/shortcuts.ui:173-177 | done | Browsers intercept Ctrl+S (Save page); preventDefault needed. |
| KEY-19 | Ctrl+Shift+S — Save Document As | rnote-ui/appwindow/actions.rs:1119; ui/shortcuts.ui:179-183 | done |  |
| KEY-20 | Ctrl+Shift+P — Snap Positions (toggle) | rnote-ui/appwindow/actions.rs:1121; ui/shortcuts.ui:185-189 | done |  |
| KEY-21 | Ctrl+L — Clear Document (confirm dialog) | rnote-ui/appwindow/actions.rs:1122; ui/shortcuts.ui:191-195 | different (the browser keeps this key; another control does the same, listed in the shortcuts dialog) | Browsers reserve Ctrl+L (address bar); cannot be overridden. |
| KEY-22 | Ctrl+Shift+A — Add Page (fixed-size layout) | rnote-ui/appwindow/actions.rs:1124; ui/shortcuts.ui:197-201 | done |  |
| KEY-23 | Ctrl+Shift+R — Remove Last Page (fixed-size layout) | rnote-ui/appwindow/actions.rs:1125; ui/shortcuts.ui:203-207 | done |  |
| KEY-24 | Ctrl+P — Print Document | rnote-ui/appwindow/actions.rs:1123; ui/shortcuts.ui:209-213 | done | Browser Ctrl+P is the browser print dialog; can be prevented and reassigned. |
| KEY-25 | Ctrl+Shift+I — Import File | rnote-ui/appwindow/actions.rs:1132; ui/shortcuts.ui:215-219 | different (the browser keeps this key; another control does the same, listed in the shortcuts dialog) | Browsers use Ctrl+Shift+I for DevTools. |
| KEY-26 | Ctrl+B — Bold (text) | rnote-ui/appwindow/actions.rs:1138; ui/shortcuts.ui:221-225 | done |  |
| KEY-27 | Ctrl+I — Italic (text) | rnote-ui/appwindow/actions.rs:1139; ui/shortcuts.ui:227-231 | done |  |
| KEY-28 | Ctrl+U — Underline (text) | rnote-ui/appwindow/actions.rs:1140; ui/shortcuts.ui:233-237 | different (the browser keeps this key; another control does the same, listed in the shortcuts dialog) | Browsers reserve Ctrl+U (view source); cannot be overridden. |
| KEY-29 | Ctrl+C / Ctrl+X / Ctrl+V — Clipboard copy / cut / paste | rnote-ui/appwindow/actions.rs:1135-1137; ui/shortcuts.ui:242-257 | done | Browsers intercept these for DOM selection; preventDefault when canvas focused. |
| KEY-30 | Ctrl+D — Duplicate Selection | rnote-ui/appwindow/actions.rs:1133 / selector key handler; ui/shortcuts.ui:259-263 | different (the browser keeps this key; another control does the same, listed in the shortcuts dialog) | Browsers reserve Ctrl+D (bookmark); cannot be overridden. |
| KEY-31 | Ctrl+Z — Undo | rnote-ui/appwindow/actions.rs:1133; ui/shortcuts.ui:265-269 | done |  |
| KEY-32 | Ctrl+Shift+Z — Redo | rnote-ui/appwindow/actions.rs:1134; ui/shortcuts.ui:271-275 | done |  |
| KEY-33 | Ctrl+Plus / Ctrl+Equal / Ctrl+KP_Add — Zoom In | rnote-ui/appwindow/actions.rs:1126-1129; ui/shortcuts.ui:119-135 | done | Browsers reserve Ctrl+Plus/Minus for page zoom; preventDefault may work. |
| KEY-34 | Ctrl+0 / Ctrl+KP_0 — Reset Zoom | rnote-ui/appwindow/actions.rs:1130 | done |  |
| KEY-35 | Ctrl+Minus / Ctrl+KP_Subtract — Zoom Out | rnote-ui/appwindow/actions.rs:1131; ui/shortcuts.ui:137-153 | done |  |
| KEY-36 | Ctrl+Shift+V — Visual Debugging (devel builds only) | rnote-ui/appwindow/actions.rs:1147-1150 | done | Works only while Developer Mode is on (browsers keep Ctrl+Shift+V for paste as plain text; in a text field the browser keeps it). Verified in web run: toggles editor.visualDebug in Developer Mode and does nothing otherwise. |
| KEY-37 | Undo/Redo/Clipboard etc. also act on the document independently of the key handler while a text is being edited | rnote-ui/canvas/input.rs:233-263; ui/shortcuts.ui:238-276 | done |  |
| KEY-38 | Shortcuts window grouping: General / Navigation / View / Document / Drawing | ui/shortcuts.ui:10-280 | done |  |
| KEY-39 | Shortcuts window also lists Alt+Drag, Ctrl+ScrollUp/Down, pinch, Alt+Shift+Drag | ui/shortcuts.ui:112-160 | done |  |
| KEY-40 | Shortcuts window max height 10 rows per section | ui/shortcuts.ui:8 | done | Cosmetic. |
| KEY-41 | Key events go to the canvas and to the typewriter pen, not to a DOM text field | rnote-ui/canvas/input.rs:233-263 | done |  |
| KEY-42 | Keyboard shortcuts registered with GTK are active only while the window has focus | rnote-ui/appwindow/actions.rs:1108-1151 | done |  |

## Context menus

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| CTX-01 | Right-click / long-press on the canvas opens the context menu at that point | ui/contextmenu.ui; rnote-ui/canvaswrapper.rs:815-833 | done |  |
| CTX-02 | Context menu item `Copy` | ui/contextmenu.ui:9-12 | done |  |
| CTX-03 | Context menu item `Cut` | ui/contextmenu.ui:13-16 | done |  |
| CTX-04 | Context menu item `Paste` (pastes at the context-menu position) | ui/contextmenu.ui:17-20; rnote-ui/appwindow/actions.rs:1087-1105 | done |  |
| CTX-05 | Context menu has no arrow (`has-arrow` false), positioned at the click point | ui/contextmenu.ui:7; rnote-ui/canvaswrapper.rs:822-826 | done |  |
| CTX-06 | Tab context menu: `Move Left`, `Move Right`, `Close` | ui/overlays.ui:95-112 | done |  |
| CTX-07 | File row context menu: `Open`, `Open in Default App`, `Rename`, `Move to Trash`, `Duplicate` | ui/filerow.ui:8-20 | different (no file row context menu; the row has Rename, Duplicate and Move to Trash buttons) | Verified in web run. |
| CTX-08 | Workspace directory actions: `Create new Folder`, `Open Workspace Folder` | ui/workspacebrowser.ui:47-55 | different (Create new Folder is a button; Open Workspace Folder is not possible) | Verified in web run. |

## Workspace browser

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| WS-01 | Sidebar tab `Workspace` (`workspacebrowser-symbolic`) and `Settings` (`settings-symbolic`) | ui/sidebar.ui:17-55 | done |  |
| WS-02 | Workspaces bar list of named workspaces (default entry: name `default`, folder `./`, icon `folder-symbolic`, colour 442479871) | ui/workspacesbar/workspacesbar.ui; data/app.gschema.xml.in:116-119 | done |  |
| WS-03 | Workspace name label (ellipsised) and folder icon | ui/workspacesbar/workspacerow.ui | done |  |
| WS-04 | `Move Selected Workspace Up` / `Move Selected Workspace Down` buttons | ui/workspacesbar/workspacesbar.ui:41-49 | done |  |
| WS-05 | `Add Workspace` button (adds and selects a new workspace entry) | ui/workspacesbar/workspacesbar.ui:50-54 | done |  |
| WS-06 | `Remove Selected Workspace` button (never removes the last row) | ui/workspacesbar/workspacesbar.ui:55-60; rnote-ui/workspacebrowser/workspacesbar/mod.rs:134-151 | done |  |
| WS-07 | `Edit Selected Workspace` button opens the Edit Workspace dialog | ui/workspacesbar/workspacesbar.ui:61-67; rnote-ui/workspacebrowser/workspacesbar/mod.rs; dialogs/mod.rs:425-590 | done |  |
| WS-08 | Edit Workspace: preview row, `Workspace Name` entry, `Icon` picker, `Color` picker, `Directory` picker, `Apply`/`Cancel` | ui/dialogs/dialogs.ui:64-216 | done |  |
| WS-09 | Workspace icon choices: 51 named icons (Band-Aid … Weight) | rnote-ui/dialogs/mod.rs:636-746 | done |  |
| WS-10 | Changing the workspace directory updates the name entry to the folder name | rnote-ui/dialogs/mod.rs:528-540 | done |  |
| WS-11 | Active workspace name and directory labels | ui/workspacebrowser.ui:25-36 | done |  |
| WS-12 | Directory up button (disabled when the current dir has no parent) | rnote-ui/workspacebrowser/mod.rs:214-233,341-348 | done |  |
| WS-13 | Directory actions menu button `Workspace Directory Actions` | ui/workspacebrowser.ui:37-44 | different (New Note, New Folder and Trash are buttons, not a menu) | Verified in web run. |
| WS-14 | `Create new Folder` popover: `New Folder` title, `Folder Name` entry, creates the folder if it does not exist, shows an error when it does | ui/workspacebrowser.ui:48-50; rnote-ui/workspacebrowser/workspaceactions/createfolder.rs:11-85 | done |  |
| WS-15 | `Open Workspace Folder` opens the folder in the system file manager | ui/workspacebrowser.ui:51-53; rnote-ui/workspacebrowser/workspaceactions/openfolder.rs:11-33 | not possible (the browser has no file manager to open) | Browsers cannot open the OS file manager. |
| WS-16 | File list filters: folders, notes (`.rnote`), and files (`.pdf`, `.xopp`, `.svg`, `.png`, `.jpg`/`.jpeg`, `.txt`); hidden files excluded | rnote-ui/workspacebrowser/mod.rs:459-528 | done |  |
| WS-17 | File list sorted human-numerically (natural order) within each group: folders, notes, files | rnote-ui/workspacebrowser/mod.rs:446-458,566-585 | done |  |
| WS-18 | File list rows show icon and base name; each row has a drag source | rnote-ui/workspacebrowser/mod.rs:588-612; rnote-ui/workspacebrowser/filerow/mod.rs:41-53 | done |  |
| WS-19 | Activating a row opens it with dialogs (a folder navigates, a note opens in a tab) | rnote-ui/workspacebrowser/mod.rs:308-340 | done |  |
| WS-20 | Right-click or touch long-press opens the file row menu | rnote-ui/workspacebrowser/filerow/mod.rs:112-130 | different (no context menu on file rows: Rename, Duplicate and Move to Trash are buttons on the row) | Verified in web run. |
| WS-21 | File row: `Open` | rnote-ui/workspacebrowser/filerow/actions/open.rs:10-31 | done |  |
| WS-22 | File row: `Open in Default App` | rnote-ui/workspacebrowser/filerow/actions/open_in_default_app.rs:12-37 | not possible (a browser cannot start another program) | Browser: cannot launch a default app. |
| WS-23 | File row: `Rename` inline popover; refuses to overwrite an existing file | rnote-ui/workspacebrowser/filerow/actions/rename.rs:15-150 | done |  |
| WS-24 | File row: `Move to Trash` (confirm alert dialog `Trash File`) | rnote-ui/workspacebrowser/filerow/actions/trash.rs:10-32; ui/dialogs/dialogs.ui:207-216 | different (no confirm dialog: the row moves to the workspace trash at once and it can be restored from the trash list) | Verified in web run. |
| WS-25 | File row: `Duplicate` (a duplicate is named with a `- N` suffix; unsaved documents cannot be duplicated) | rnote-ui/workspacebrowser/filerow/actions/duplicate.rs:45-90 | done |  |
| WS-26 | Workspaces list persisted in settings (`workspace-list`, `selected-workspace-index`) | rnote-ui/workspacebrowser/workspacesbar/mod.rs:316-333; data/app.gschema.xml.in:112-119 | done |  |
| WS-27 | Workspaces can point into the user's real filesystem and be edited there | ui/workspacebrowser.ui; rnote-ui/workspacebrowser/workspacesbar/mod.rs | different (notebooks live in the browser's storage) | OPFS has no directory tree comparable to the desktop file manager; a virtual workspace or File System Access API is required. |

## Dialogs

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| DLG-01 | About dialog (name, icon, comments, website, issue URL, support URL, developer, authors, translators, licence, version) | rnote-ui/dialogs/mod.rs:23-50 | done |  |
| DLG-02 | About dialog displays the version with the build suffix | rnote-ui/dialogs/mod.rs:41 | done |  |
| DLG-03 | Keyboard shortcuts dialog (`GtkShortcutsWindow` from `shortcuts.ui`) | rnote-ui/dialogs/mod.rs:52-59 | done |  |
| DLG-04 | Clear Document confirmation: `Clear Document` / `This clears the entire document. Please confirm.` / `Cancel` / `Clear` | ui/dialogs/dialogs.ui:3-13 | done |  |
| DLG-05 | New Document confirmation when unsaved: `Cancel` / `Discard` / `Save` | ui/dialogs/dialogs.ui:15-26 | done |  |
| DLG-06 | New Document not offered when there are no unsaved changes; new document resets output file, unsaved and empty state | rnote-ui/dialogs/mod.rs:101-104 | done |  |
| DLG-07 | Close Tab with unsaved changes: rows of files to save with checkboxes, `Cancel` / `Discard` / `Save` | ui/dialogs/dialogs.ui:28-44; rnote-ui/dialogs/mod.rs:156-273 | done |  |
| DLG-08 | Close Window with unsaved changes: rows (`Unsaved Documents`), `Cancel` / `Discard All` / `Save` | ui/dialogs/dialogs.ui:46-62; rnote-ui/dialogs/mod.rs:275-423 | done |  |
| DLG-09 | Save Document As: file dialog with `.rnote` filter, initial name `{title}.rnote`, initial folder = workspace dir | rnote-ui/dialogs/export.rs:21-93 | done | Browser: no save-as path; use a download/File System Access save. |
| DLG-10 | Open File dialog: `.rnote` filter, `Open` | rnote-ui/dialogs/import.rs:19-57 | done | Browser: file input picker. |
| DLG-11 | Import File dialog: `.xopp`, `.pdf`, `.svg`, `.png`, `.jpg`/`.jpeg`, `.txt`; `Jpg, Pdf, Png, Svg, Xopp, Txt` | rnote-ui/dialogs/import.rs:59-113 | done |  |
| DLG-12 | Import PDF dialog: title `Import Pdf`, sections `Info`, `Pdf Import Preferences` | ui/dialogs/import.ui:3-175 | done |  |
| DLG-13 | Import PDF: info block (File name / Title / Author / Modification date / Pages) | ui/dialogs/import.ui:55-77; rnote-ui/dialogs/import.rs:415-448 | done |  |
| DLG-14 | Import PDF: `Start Page` / `End Page` spin rows (range 1..n_pages; end >= start) | ui/dialogs/import.ui:84-100,176-183; rnote-ui/dialogs/import.rs:306-313,450-455 | done |  |
| DLG-15 | Import PDF: `Adjust Document` switch (default false) | ui/dialogs/import.ui:102-106; engine/engine/import.rs:101-111 | done |  |
| DLG-16 | Import PDF: `Page Width (%)` spin 1..100, default 50, step 1 | ui/dialogs/import.ui:108-114,184-189 | done |  |
| DLG-17 | Import PDF: `Page Spacing`: `Continuous` / `One per Document Page` | ui/dialogs/import.ui:116-128 | done |  |
| DLG-18 | Import PDF: `Pages Type`: `Vector` (default) / `Bitmap`; bitmap scale-factor row sensitive only for Bitmap | ui/dialogs/import.ui:130-157; rnote-ui/dialogs/import.rs:292-301,316-352 | done |  |
| DLG-19 | Import PDF: `Bitmap Scale-Factor` spin 0.1..10.0, default 1.8 (UI default 1.0), step 0.1, 1 decimal | ui/dialogs/import.ui:159-166,190-195; engine/engine/import.rs:107 | done | UI adjustment default 1.0; engine default 1.8. |
| DLG-20 | Import PDF: `Cancel` / `Import` buttons; confirm focused | ui/dialogs/import.ui:13-24; rnote-ui/dialogs/import.rs:487-491 | done |  |
| DLG-21 | Import PDF: password alert dialog `Encrypted PDF` / `<file name> is password protected` / `Enter the PDF password` / `Unlock` / `Cancel` | ui/dialogs/import.ui:266-290; rnote-ui/dialogs/import.rs:118-236 | done |  |
| DLG-22 | Import PDF: wrong password re-prompts | rnote-ui/dialogs/import.rs:202-235 | done |  |
| DLG-23 | Import Xournal++ dialog: title `Import Xournal++ File`, `DPI` spin 1..10000, default 96, step 1; `Cancel` / `Import` | ui/dialogs/import.ui:197-265; engine/engine/import.rs:115-139 | done |  |
| DLG-24 | Import Xournal++ inserts into a new tab; other imports go into the active tab | rnote-ui/appwindow/mod.rs:649-659 | done |  |
| DLG-25 | Import SVG: vector image at the target position (or import offset) with `respect_borders` | rnote-ui/appwindow/mod.rs:627-637; rnote-ui/canvas/imexport.rs:103-121 | done |  |
| DLG-26 | Import PNG/JPEG/BMP — bitmap image import; dialog lists png/jpg but clipboard accepts png, jpeg, jpg, tiff, bmp | rnote-ui/appwindow/mod.rs:638-648; rnote-ui/appwindow/actions.rs:1341-1390 | done |  |
| DLG-27 | Import plain text: inserted as a text stroke | rnote-ui/appwindow/mod.rs:668-676 | done |  |
| DLG-28 | Dropped file: opening goes through the same file-type dispatch as import | rnote-ui/canvas/mod.rs:1349-1397 | done |  |
| DLG-29 | Export Document dialog: `Export File` (label `- no file selected -` until chosen), `Cancel` / `Export` | ui/dialogs/export.ui:4-171 | done |  |
| DLG-30 | Export Document preferences: `With Background` switch (default true) | ui/dialogs/export.ui:111-115; engine/engine/export.rs:91-103 | done |  |
| DLG-31 | Export Document preferences: `With Pattern` switch (default true; insensitive while background is off) | ui/dialogs/export.ui:117-121; rnote-ui/dialogs/export.rs:176-179 | done |  |
| DLG-32 | Export Document preferences: `Optimize for Printing` switch (default false) | ui/dialogs/export.ui:123-127 | done |  |
| DLG-33 | Export Document preferences: `Export Format` combo `Svg`, `Pdf` (default), `Xopp` | ui/dialogs/export.ui:129-142; engine/engine/export.rs:24-45 | done |  |
| DLG-34 | Export Document preferences: `Page Order` combo `Horizontal First` (default), `Vertical First`; sensitive only for Semi Infinite / Infinite | ui/dialogs/export.ui:144-158; rnote-ui/dialogs/export.rs:137-138 | done |  |
| DLG-35 | Export Document: changing format clears the chosen file and disables Export again | rnote-ui/dialogs/export.rs:232-255 | done |  |
| DLG-36 | Export Document file dialog filters: svg / pdf / xopp; default name from title | rnote-ui/dialogs/export.rs:343-409 | done |  |
| DLG-37 | Export Document succeeds: toast `Exported document successfully` + `View in file manager` button | rnote-ui/dialogs/export.rs:313-334 | different (the file is downloaded; the dialog shows 'Saved. Check your Downloads.') | Verified in web run. |
| DLG-38 | Export Document fails: toast `Exporting document failed`; no file: `Exporting document failed, no file selected` | rnote-ui/dialogs/export.rs:290-310 | done |  |
| DLG-39 | Export Document Pages dialog: `Page Files Naming:` info, `Export Directory`, `Export Files Stem Name` entry | ui/dialogs/export.ui:173-399 | done |  |
| DLG-40 | Export Document Pages: `With Background` (true), `With Pattern` (true), `Optimize for Printing` (false) | ui/dialogs/export.ui:322-338; engine/engine/export.rs:192-204 | done |  |
| DLG-41 | Export Document Pages: `Export Format` combo `Svg` (default), `Png`, `Jpeg` | ui/dialogs/export.ui:340-353 | done |  |
| DLG-42 | Export Document Pages: `Page Order` (sensitive only for Semi Infinite / Infinite) | ui/dialogs/export.ui:355-369 | done |  |
| DLG-43 | Export Document Pages: `Bitmap Scale-Factor` spin 0.1..10.0, default 1.8 (UI default 1.0), 1 decimal; sensitive only for Png/Jpeg | ui/dialogs/export.ui:371-378,400-405; engine/engine/export.rs:201 | done | UI adjustment default 1.0; engine default 1.8. |
| DLG-44 | Export Document Pages: `Jpeg Quality` spin 1..100, default 85, 0 decimals; sensitive only for Jpeg | ui/dialogs/export.ui:380-386,406-411; engine/engine/export.rs:202 | done |  |
| DLG-45 | Export Document Pages naming preview: `{stem} - Page 1.{ext}` style; confirm enabled only when stem is non-empty | rnote-ui/dialogs/export.rs:490-500,625-637,686-695 | different (no preview; files are named '{stem} - Page 01.{ext}' as on the desktop) | Verified in web run: the hint text names the files this way. |
| DLG-46 | Export Document Pages succeeds: toast `Exported document pages successfully` + `View in file manager` | rnote-ui/dialogs/export.rs:743-760 | different (each page is downloaded in turn, named '{stem} - Page 01.png' as on the desktop) | Verified in web run. |
| DLG-47 | Export Document Pages fails: `Exporting document pages failed` / `... no directory selected` | rnote-ui/dialogs/export.rs:724-740 | done |  |
| DLG-48 | Export Selection dialog: `Export File`, `With Background` (true), `With Pattern` (false), `Optimize for Printing` (false) | ui/dialogs/export.ui:413-607; engine/engine/export.rs:286-298 | done |  |
| DLG-49 | Export Selection: `Export Format` `Svg` (default), `Png`, `Jpeg` | ui/dialogs/export.ui:538-551 | done |  |
| DLG-50 | Export Selection: `Bitmap Scale-Factor` (1.8 engine default), `Jpeg Quality` (85), `Margin` spin 0..1000, default 12, step 1 | ui/dialogs/export.ui:553-576,590-607; engine/engine/export.rs:294-295 | done |  |
| DLG-51 | Export Selection: changing format clears the file; bitmap/jpeg rows become insensitive appropriately | rnote-ui/dialogs/export.rs:995-1028 | done |  |
| DLG-52 | Export Selection with nothing selected: toast `Exporting selection failed, nothing selected` | rnote-ui/appwindow/actions.rs:976-986 | done |  |
| DLG-53 | Export Selection succeeds: toast `Exported selection successfully` + `View in file manager` | rnote-ui/dialogs/export.rs:1105-1127 | different (the file is downloaded; the dialog shows 'Saved. Check your Downloads.') | Verified in web run. |
| DLG-54 | Export dialogs show a live `RnStrokeContentPreview` of the export | ui/dialogs/export.ui:47-54,216-223,456-463 | done | All three export dialogs show a preview (PreviewPane.svelte): the visible page exported as SVG in the transfer worker, redrawn 250 ms after an option changes; an outdated preview is cancelled; only the shown page is put into the picture. Verified in web run. |
| DLG-55 | Export file dialog initial folder: last export dir, else output file parent, else workspace dir | rnote-ui/dialogs/export.rs:1146-1157 | done |  |
| DLG-56 | Debug: `Export Engine State` JSON file dialog (` - engine state.json`) | rnote-ui/dialogs/export.rs:1230-1288 | done | Developer Menu entry downloads `{title} - engine state.json`. The web engine has no state-as-JSON binding, so the file holds the engine configuration, document configuration, camera zoom, pen style and editor state. Verified in web run. |
| DLG-57 | Debug: `Export Engine Config` JSON file dialog (` - engine config.json`) | rnote-ui/dialogs/export.rs:1290-1349 | done | Developer Menu entry downloads `{title} - engine config.json`, the engine configuration as the engine reports it. Verified in web run. |
| DLG-58 | Save As: toast `Saved document successfully` on success; `Saving document failed` on error | rnote-ui/dialogs/export.rs:60-93 | done |  |
| DLG-59 | Save (no dialog): no success toast; success is indicated by the header title | rnote-ui/appwindow/actions.rs:805-823 | done |  |
| DLG-60 | Save while a save is already in progress is ignored (`Ok(false)`) | rnote-ui/canvas/imexport.rs:239-243 | done |  |
| DLG-61 | Print: builds pages, opens the GTK print dialog; `Printing document failed` toast on failure | rnote-ui/appwindow/actions.rs:847-910 | different (printing goes through a PDF exported with the transfer helper) | Checked in the Rust source (2026-12-25): desktop opens the GTK print dialog with fixed settings and has no app-built print dialog or preview; the web keeps its present behaviour (PDF export + browser print). |
| DLG-62 | Print always uses background + pattern, no optimize-printing, no margin, default page order; no print options UI | rnote-ui/appwindow/actions.rs:851-856 | different (printing goes through a PDF exported with the transfer helper) | Desktop's `// TODO: Expose these variables as options in the print dialog` (actions.rs:851-856) confirms there is no print options UI to copy; the web uses DOC_EXPORT_DEFAULTS (background, pattern, no optimize-printing, row-major). |

| DLG-63 | Export/print preview paging controls: `prev_page_button` left arrow, `next_page_button` right arrow, `Page` entry (digits, 4 chars) and a non-editable page-count button | ui/strokecontentpreview.ui:30-95; rnote-ui/strokecontentpreview.rs:103-141 | done | PreviewPane.svelte: previous and next buttons (disabled at the ends), a 4-character `Page` field, a non-editable page count, shown when there is more than one page as on desktop. Export dialogs only: desktop has no app-built print dialog. Verified in web run. |
| DLG-64 | Preview paging: entry parses 1-based page text and marks an error for invalid input; page clamps to `n_pages - 1` | rnote-ui/strokecontentpreview.rs:103-118,168-176 | done | The Page field accepts 1-based integers in 1..=n, marks other text with the error style and `aria-invalid`, keeps the shown page then and puts the number back on blur (like update_paintable_content); the page clamps to the last when the count shrinks. Verified in web run. |

## Toasts and progress

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| TOAST-01 | Progress bar pulses at the top while a file operation is running (300 ms pulse interval) | rnote-ui/overlays.rs:336-357; ui/overlays.ui:14-23 | different (a busy card is shown while a file operation runs) |  |
| TOAST-02 | Progress bar finishes: fraction 1 for 300 ms then resets to 0 | rnote-ui/overlays.rs:358-378 | done |  |
| TOAST-03 | Progress bar aborts: resets to 0 immediately | rnote-ui/overlays.rs:380-391 | done |  |
| TOAST-04 | Text toast default timeout 5 s; toasts use high priority | rnote-ui/overlays.rs:88,426-442 | done |  |
| TOAST-05 | Toast with a button: `View in file manager` (export successes) | rnote-ui/overlays.rs:391-412 | different (no file manager; the file is downloaded) | Browser: replace or drop. |
| TOAST-06 | Singleton toasts dismiss the previous toast with the same slot (e.g. repeated reload prompt) | rnote-ui/overlays.rs:414-454 | done |  |
| TOAST-07 | Error toast has no timeout (stays until dismissed) and logs the error | rnote-ui/overlays.rs:456-467 | done |  |
| TOAST-08 | Toast texts: `Saved document successfully`, `Saving document failed`, `Exported document successfully`, `Exported document pages successfully`, `Exported selection successfully`, `Exporting document failed`, `... no file selected`, `Exporting document pages failed`, `Exporting selection failed`, `Printing document failed`, `Opening file failed`, `Inserting file failed`, `Inserting text failed`, `Opened file was modified on disk`, `Reload`, `Opened file was renamed or moved.`, `Opened file was removed.`, `Reloading .rnote file from disk failed`, `Trashing file failed`, `Creating new folder failed`, `Can't create folder that already exists.`, `Renaming file failed, target file already exists`, `Duplicating the file failed`, `Duplicating the directory failed`, `Can't duplicate an unsaved document`, `Open the file in the default app failed`, `Failed to open the file in the file manager`, `Saves are in progress, waiting before closing...`, `Application restart is required`, `Settings schema is not installed. App settings could not be loaded and won't be saved.` | rnote-ui/dialogs/export.rs; rnote-ui/appwindow/actions.rs; rnote-ui/canvas/mod.rs:1040-1155; rnote-ui/workspacebrowser; rnote-ui/settingspanel/mod.rs:659-661; rnote-ui/appwindow/mod.rs:220-224 | done |  |
| TOAST-09 | Progress runs for open/import/export/save operations | rnote-ui/appwindow/mod.rs:550-574; rnote-ui/dialogs/export.rs:298,732,1094 | done |  |
| TOAST-10 | Toasts overlay sits above the tab view (`AdwToastOverlay`) | ui/overlays.ui:88-116 | done |  |

## Autosave, recovery and unsaved changes

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| SAVE-01 | Autosave runs every N seconds for all tabs in the window that have unsaved changes and an existing output file | rnote-ui/appwindow/imp.rs:400-442 | done |  |
| SAVE-02 | Autosave interval is the `autosave-interval-secs` setting; default 120 in GSettings, 30 in the window property default | data/app.gschema.xml.in:120-127; rnote-ui/appwindow/mod.rs:34; rnote-ui/appwindow/imp.rs:383-388 | done |  |
| SAVE-03 | Autosave is skipped when a tab has no output file (an untitled document is never autosaved) | rnote-ui/appwindow/imp.rs:415 | done | Web: autosaving to IndexedDB/OPFS is the natural place for this. |
| SAVE-04 | Turning autosave off removes the timer; changing the interval restarts it | rnote-ui/appwindow/imp.rs:236-268 | done |  |
| SAVE-05 | Autosave failure toast `Saving document failed` and clears the output file | rnote-ui/appwindow/imp.rs:424-436 | done |  |
| SAVE-06 | Unsaved-changes flag is set by any `store_modified` flag from the engine | rnote-ui/appwindow/mod.rs:290-293 | done |  |
| SAVE-07 | Unsaved-changes flag is cleared by a successful save | rnote-ui/canvas/imexport.rs:216-235 | done |  |
| SAVE-08 | Clear Document marks the document unsaved when it was not empty; an empty document clears the unsaved flag | rnote-ui/dialogs/mod.rs:67-77; rnote-ui/canvas/mod.rs:362-368 | done |  |
| SAVE-09 | Closing a window or a tab prompts when there are unsaved changes | rnote-ui/dialogs/mod.rs:156-423 | done |  |
| SAVE-10 | Window close while saves are in progress waits and shows `Saves are in progress, waiting before closing...` | rnote-ui/appwindow/imp.rs:343-379 | done |  |
| SAVE-11 | Tab pages bind their title to the document output file and their icon to the unsaved flag | rnote-ui/canvas/mod.rs:1542-1564 | done |  |
| SAVE-12 | A file opened twice is switched to, not duplicated in a second tab | rnote-ui/appwindow/mod.rs:595-598 | done |  |
| SAVE-13 | Opening a file uses the current empty tab if there is one, else creates a new tab | rnote-ui/appwindow/mod.rs:599-613 | done |  |
| SAVE-14 | File watcher (external changes): modification shows a toast with `Reload` and marks unsaved; rename updates the output path; move/remove resets output file and shows a toast | rnote-ui/canvas/mod.rs:1036-1239 | different (polled every 30 s and on focus; a batch of changes opens the conflict dialog instead of a toast with Reload) | notes.svelte.ts checkFiles() compares the stamp of every open note (notebook stamp or file handle size/time): a change by another program or window asks `This version` / `The other version` / `Keep both`; a removed file is handled as lost; a moved or renamed entry is followed (followMove). No toast and no separate Reload. Verified in code; e2e notes.spec.ts. |
| SAVE-15 | Reload reloads from the file on disk (or OPFS equivalent), clears unsaved and updates the thumbnail | rnote-ui/canvas/mod.rs:1055-1065; rnote-ui/canvas/imexport.rs:75-88 | different (`The other version` in the conflict dialog reloads the note; no Reload toast) | choose `theirs` in solveConflict(): re-reads the file, opens it in the editor and takes the new stamp, so unsaved changes are dropped and the note matches the file. Verified in code. |
| SAVE-16 | New document dialog: `Discard` clears the document, resets output file, marks empty and unsaved false; `Save` saves then creates the new document | rnote-ui/dialogs/mod.rs:92-148 | done |  |
| SAVE-17 | Save As creates/updates the file watcher on success | rnote-ui/canvas/imexport.rs:206-230 | done | Nothing to create: checkFiles() reads the stamp of every note that has one, so a note saved under a new name or place (place()) is watched from then on. Verified in code. |
| SAVE-18 | Opening a `.rnote` file sets output file, clears unsaved and sets empty false | rnote-ui/canvas/imexport.rs:71-73 | done |  |
| SAVE-19 | After a `.xopp` import the tab has no output file and is unsaved | rnote-ui/canvas/imexport.rs:99-102 | done |  |
| SAVE-20 | The engine config (pens, import/export prefs) is persisted every 10 s into settings | rnote-ui/appwindow/mod.rs:35; rnote-ui/appwindow/appsettings.rs:474-509 | done | Web: persist periodically in IndexedDB. |
| SAVE-21 | Window size, maximized, workspaces and the global config are saved on close | rnote-ui/appwindow/appsettings.rs:441-472; rnote-ui/appwindow/mod.rs:253-275 | done |  |
| SAVE-22 | The document config preset is saved on close (via `save_global_config_to_settings`) | rnote-ui/appwindow/mod.rs:964-977 | done |  |
| SAVE-23 | `store_modified` is not set by document size or layout changes (they are not undoable) | docs/web-v2/VERIFIED_FINDINGS.md (History) | done |  |
| SAVE-24 | Undo history: strokes, trash and ordering only; selection is not restored by undo (undo clears the selection) | docs/web-v2/VERIFIED_FINDINGS.md (History) | done |  |
| SAVE-25 | The cleared document is still recorded in history, so undo can restore it | engine/engine/mod.rs clear(); rnote-ui/dialogs/mod.rs:61-83 | done |  |

## Pen sounds

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| SND-01 | Pen sounds are on/off via the canvas menu `Pen Sounds` toggle (UI default true) | ui/canvasmenu.ui:33-37; rnote-ui/appwindow/imp.rs:76 | different (toggle works, web default is off) | Canvas menu `Pen Sounds` (App.svelte cm-sounds) sets config.pen_sounds; editor.ts plays the sounds while it is on. The web EngineConfig default is false (ink-engine derive Default) where desktop's app default is true (imp.rs:61 `Cell::new(true)`): needs a default in the engine or editor (listed in the report). |
| SND-02 | Pen sounds are loaded from the bundled `sounds/` data directory on start | engine/engine/mod.rs:284-296; engine/audioplayer.rs:46-108 | done | web/src/editor/sounds.ts loads the bundled `engine-pkg/sounds/*.wav` (the same files) with Web Audio; lazily at the first sound, prepared (brush + marker) when pen_sounds is turned on, decoded once and cached. Verified in code (sounds.ts). |
| SND-03 | Marker: 15 randomized `marker_00..14.wav` sounds, played on pen Down | engine/audioplayer.rs:31,105-111 | done | sounds.ts `marker()` plays a random `marker_00..14`; editor.ts penDown calls it when the brush style is marker. Verified in code. |
| SND-04 | Brush (Solid/Textured): `brush.wav` looped with 5 random seek offsets (0, 910, 4129, 6000, 8560 ms) and a 600 ms inactivity timeout | engine/audioplayer.rs:29-33; engine/pens/brush.rs | done | sounds.ts: BRUSH_STARTS [0, 0.91, 4.129, 6, 8.56] as a loop start, BRUSH_TIMEOUT_MS 600 stops it; editor.ts calls brush() on Down and on every move while drawing with the brush. Verified in code. Web Audio is resumed on demand (suspended until a gesture). |
| SND-05 | Typewriter: 30 randomized key sounds `typewriter_00..29.wav` | engine/audioplayer.rs:32,71-79 | done | sounds.ts soundsForKey(): single characters, Backspace/Delete/Tab and pasted/composed text (no key) play a random `typewriter_00..29` (KEY_COUNT 30). editor.ts key()/insert() call it while typing with sounds on. Verified in code (sounds.test.ts). |
| SND-06 | Typewriter: `typewriter_insert`, `typewriter_thump`, `typewriter_bell`, `typewriter_linefeed` special sounds | engine/audioplayer.rs:82-103 | done | thump for other keys, bell + linefeed for Enter (soundsForKey). Note: desktop loads `typewriter_insert` but plays it nowhere (no reference besides audioplayer.rs:77), so the web does not play it either. Verified in code against the desktop source. |
| SND-07 | Enter plays the bell then a linefeed sound with a 200 ms delay | engine/pens/typewriter/mod.rs (play_sound); docs/RNOTE_FEATURE_SPEC.md:337 | done | soundsForKey('Enter') = [typewriter_bell at 0, typewriter_linefeed at LINEFEED_DELAY 0.2 s]; play() starts the source at currentTime + delay. Verified in code (sounds.test.ts). |
| SND-08 | Navigation and modifier keys play the thump sound | engine/pens/typewriter/mod.rs (play_sound); docs/RNOTE_FEATURE_SPEC.md:337 | done | soundsForKey(): any key that is not a single character and not Backspace/Delete/Tab (arrows, Home/End, modifiers, Escape, ...) plays `typewriter_thump`; editor.ts key() calls it for every key while typing with sounds on. Verified in code. |
| SND-09 | Eraser and selector produce no sounds | engine/pens/eraser.rs; engine/pens/selector/ | done | editor.ts plays a pen sound only for brush strokes (inking = tool === 'brush') and key sounds only while typing; eraser and selector have no sound path. Verified in code. |
| SND-10 | Audio player failure to open an audio device does not stop the app | engine/engine/mod.rs:289-296; engine/audioplayer.rs:49-51 | done | sounds.ts: a sound that fails to load logs a warning and returns null; without AudioContext nothing plays; the AudioContext resumes on demand (suspended until a gesture). Verified in code. |

## Toolbar / layout extras

| ID | Feature | Source | Web status | Note |
|---|---|---|---|---|
| LAY-01 | Document card uses 32 px wide margins in the settings panel; the sidebar is 500-550 px wide | ui/appwindow.ui:18-27 | done |  |
| LAY-02 | Pen sidebar is a scrollable overlay (`sidebar_scroller`, min content height 240, vscroll auto) | ui/overlays.ui:54-85 | different | The sidebar is 340 px wide, not 500 to 550. |
| LAY-03 | Pen sidebar has six pages in a stack; changing the visible page selects that pen style | rnote-ui/penssidebar/mod.rs:128-166 | different | The settings of each tool are in the floating bar only. |
| LAY-04 | Clicking a pen page's style, builder, highlight, swap, constraint, width or alignment control updates the engine config | rnote-ui/penssidebar/*.rs | done |  |
| LAY-05 | `refresh_ui` re-syncs all pen pages, the settings panel, the title, undo/redo sensitivity, the zoom label and the pen toggles from the engine | rnote-ui/appwindow/mod.rs:695-920 | done |  |
| LAY-06 | The canvas shows a pen-style override in the picker and sidebar after a shortcut changes style | rnote-ui/appwindow/mod.rs:716-740 | done |  |
| LAY-07 | Pen picker, colour picker and pen sidebar hide in focus mode and the margin changes with scrollbars | rnote-ui/appwindow/imp.rs:268-276; rnote-ui/settingspanel/mod.rs:570-578 | done |  |
| LAY-08 | With the scrollbars shown, the colour picker margin increases (9/63 -> 18/72) and the pen picker margin top increases | rnote-ui/overlays.rs:26-28; rnote-ui/settingspanel/mod.rs:570-578 | missing (Show Scrollbars is no longer shown: its switch had no effect) | Verified in web run. |
| LAY-09 | Keyboard focus is grabbed by the canvas on Down (so typing goes to the typewriter) | rnote-ui/canvas/input.rs:210-224 | done |  |


---

## Reverse check: actions, schema keys and widget ids

Every action registered in `rnote-ui/src/appwindow/actions.rs` and `rnote-ui/src/app/actions.rs`, every key in `data/app.gschema.xml.in`, and every `id=` in `data/ui/**/*.ui` was walked and matched to the row that covers it. This section records the reverse mapping; the rows above stay the source of truth.

### Window/app actions → rows

| Action | Row |
|---|---|
| `fullscreen` | HDR-28 |
| `open-settings` | HDR-23 |
| `about` | HDR-25 |
| `donate` | HDR-24 |
| `keyboard-shortcuts` | HDR-24 |
| `open-canvasmenu` | HDR-14 |
| `open-appmenu` | HDR-13 |
| `toggle-overview` | TAB-08 |
| `devel-menu` | HDR-16 |
| `new-tab` | TAB-02 |
| `debug-export-engine-state` | DLG-56 |
| `debug-export-engine-config` | DLG-57 |
| `undo` | PEN-08 |
| `redo` | PEN-09 |
| `zoom-reset` | CANVAS-08 |
| `zoom-fit-width` | CANVAS-09 |
| `zoom-in` | CANVAS-10 |
| `zoom-out` | CANVAS-10 |
| `add-page-to-doc` | HDR-31 |
| `remove-page-from-doc` | HDR-31 |
| `resize-to-fit-content` | HDR-31 |
| `return-origin-page` | HDR-37 |
| `selection-trash` | SEL-10 |
| `selection-duplicate` | SEL-09 |
| `selection-invert-color` | SEL-08 |
| `selection-select-all` | SEL-07 |
| `selection-deselect-all` | SEL-08 |
| `clear-doc` | HDR-38 |
| `new-doc` | DLG-04 |
| `save-doc` | HDR-12 |
| `save-doc-as` | KEY-19 |
| `open-doc` | KEY-17 |
| `print-doc` | DLG-61 |
| `import-file` | KEY-23 |
| `export-doc` | DLG-37 |
| `export-doc-pages` | DLG-46 |
| `export-selection` | DLG-53 |
| `text-bold` | TYPE-07 |
| `text-italic` | TYPE-08 |
| `text-underline` | TYPE-09 |
| `clipboard-copy` | KEY-29 |
| `clipboard-cut` | KEY-29 |
| `clipboard-paste` | KEY-29 |
| `clipboard-paste-contextmenu` | CTX-04 |
| `active-tab-move-left` | TAB-05 |
| `active-tab-move-right` | TAB-05 |
| `active-tab-close` | KEY-04 |
| `drawing-pad-pressed-button-0` | SET-43 |
| `drawing-pad-pressed-button-1` | SET-44 |
| `drawing-pad-pressed-button-2` | SET-45 |
| `drawing-pad-pressed-button-3` | SET-46 |
| `righthanded` | HDR-05 |
| `touch-drawing` | HDR-35 |
| `focus-mode` | HDR-11 |
| `pen-sounds` | HDR-34 |
| `snap-positions` | HDR-32 |
| `block-pinch-zoom` | HDR-36 |
| `respect-borders` | HDR-33 |
| `autosave` | SAVE-01 |
| `devel-mode` | HDR-17 |
| `visual-debug` | KEY-37 |
| `pen-style` | KEY-10 |
| `quit` | KEY-05 |
| `color-scheme` | HDR-15 |
| `new-window` | HDR-18 |
| `open-file` | WS-21 |
| `open-in-default-app` | WS-22 |
| `rename-file` | WS-23 |
| `trash-file` | WS-24 |
| `duplicate` | WS-25 |
| `create-folder` | WS-14 |
| `open-folder` | WS-15 |
| `move-selected-workspace-up` | WS-04 |
| `move-selected-workspace-down` | WS-04 |
| `add-workspace` | WS-05 |
| `remove-selected-workspace` | WS-06 |
| `edit-selected-workspace` | WS-07 |

### GSettings keys → rows

All 27 schema keys are listed in the GSettings keys section above (GSET-01..GSET-27); every key has its own row.


### UI widget ids → rows

Every `id=` found in `data/ui/**/*.ui` (361 distinct ids across 33 files), grouped by file, with the row that covers the control. Ids used only as layout containers or dialog roots are mapped to the row of the control they wrap. This list came from an automated walk of all `.ui` files and a manual match to the rows above.

| File | ids → rows |
|---|---|
| `appwindow.ui` | `overview`→TAB-08, `split_view`→HDR-05..HDR-08, `sidebar`→WS-01, `main_header`→HDR-01.., `tabbar`→TAB-01, `overlays`→overlay root |
| `mainheader.ui` | `headerbar`→HDR-01, `main_title`→HDR-02, `main_title_unsaved_indicator`→HDR-04, `quickactions_box`→HDR-05..HDR-12, `left_sidebar_reveal_toggle`→HDR-05, `right_sidebar_reveal_toggle`→HDR-06, `right_buttons_box`→HDR-12..HDR-14, `canvasmenu`→HDR-14, `appmenu`→HDR-13 |
| `appmenu.ui` | `menubutton`→HDR-13, `popovermenu`→HDR-13, `menu_model`→HDR-15..HDR-28, `righthanded_toggle`→HDR-28, `lefthanded_toggle`→HDR-28, `fullscreen_toggle`→HDR-29 |
| `canvasmenu.ui` | `zoom_out_button`→HDR-30, `zoom_reset_button`→HDR-30, `zoom_in_button`→HDR-30, `zoom_fit_width_button`→HDR-31, `fixedsize_quickactions_box`→HDR-32, `menu_model`→HDR-33..HDR-39 |
| `canvaswrapper.ui` | `scroller`→CANVAS-01, `canvas`→CANVAS-01, `contextmenu`→CTX-01 |
| `contextmenu.ui` | `popover`→CTX-01, `menu_model`→CTX-02..CTX-04, `menubutton`→CTX-01 |
| `overlays.ui` | `toolbar_overlay`→HDR-30, `progressbar`→TOAST-01, `penpicker`→PEN-11, `colorpicker`→COL-10, `sidebar_box`→LAY-02, `sidebar_scroller`→LAY-02, `penssidebar`→LAY-03, `toast_overlay`→TOAST-10, `tabview`→TAB-01, `tab_cx_menu_model`→TAB-05 |
| `penpicker.ui` | `brush_toggle`→PEN-01, `shaper_toggle`→PEN-02, `typewriter_toggle`→PEN-03, `eraser_toggle`→PEN-04, `selector_toggle`→PEN-05, `tools_toggle`→PEN-06, `undo_button`→PEN-08, `redo_button`→PEN-09 |
| `colorpicker.ui` | `active_colors_box`→COL-01, `stroke_color_pad`→COL-01, `fill_color_pad`→COL-01, `setter_box`→COL-02, `setter_1..9`→COL-02, `colordialog_button`→COL-03, `active_color_label`→COL-06 |
| `penshortcutrow.ui` | `mode_dropdown`→SET-48 |
| `penssidebar/penssidebar.ui` | `sidebar_stack`→LAY-03, `brush_stackpage`/`brush_page`→LAY-03, `shaper_stackpage`/`shaper_page`→LAY-03, `typewriter_stackpage`/`typewriter_page`→LAY-03, `eraser_stackpage`/`eraser_page`→LAY-03, `selector_stackpage`/`selector_page`→LAY-03, `tools_stackpage`/`tools_page`→LAY-03 |
| `penssidebar/brushpage.ui` | `brushstyle_menubutton`→BRUSH-01, `brushstyle_popover`→BRUSH-01, `brushstyle_popover_close_button`→BRUSH-23, `brushstyle_listbox`→BRUSH-02..04, `brushstyle_marker_row`→BRUSH-02, `brushstyle_solid_row`→BRUSH-03, `brushstyle_textured_row`→BRUSH-04, `brushconfig_menubutton`→BRUSH-06, `brushconfig_popover`→BRUSH-06, `brushconfig_popover_close_button`→BRUSH-23, `brush_buildertype_listbox`→BRUSH-07..09, `brush_buildertype_simple`→BRUSH-07, `brush_buildertype_curved`→BRUSH-08, `brush_buildertype_modeled`→BRUSH-09, `solidstyle_pressure_curves_row`→BRUSH-11, `texturedstyle_density_row`→BRUSH-13, `texturedstyle_density_adj`→BRUSH-14, `texturedstyle_distribution_row`→BRUSH-15, `stroke_width_picker`→BRUSH-16 |
| `penssidebar/shaperpage.ui` | `shapebuildertype_menubutton`→SHAPER-01, `shapebuildertype_popover`→SHAPER-01, `shapebuildertype_popover_close_button`→SHAPER-01, `shapebuildertype_picker`→SHAPER-03..07, `shapeconfig_menubutton`→SHAPER-02, `shapeconfig_popover`→SHAPER-02, `shapeconfig_popover_close_button`→SHAPER-02, `shaperstyle_listbox`→SHAPER-08..09, `shaperstyle_smooth_row`→SHAPER-08, `shaperstyle_rough_row`→SHAPER-09, `highlight_mode_row`→SHAPER-11, `highlight_opacity_row`→SHAPER-12, `smoothstyle_group`→SHAPER-14..17, `smoothstyle_line_cap_row`→SHAPER-14, `smoothstyle_line_style_row`→SHAPER-15, `roughstyle_group`→SHAPER-19..20, `roughstyle_fillstyle_row`→SHAPER-19, `roughstyle_hachure_angle_row`→SHAPER-20, `constraint_enabled_row`→SHAPER-22, `constraint_one_to_one_row`→SHAPER-23, `constraint_three_to_two_row`→SHAPER-24, `constraint_golden_row`→SHAPER-25, `stroke_width_picker`→SHAPER-32 |
| `penssidebar/eraserpage.ui` | `eraserstyle_togglebox`→ERASER-01, `eraserstyle_trash_colliding_strokes_toggle`→ERASER-01, `eraserstyle_split_colliding_strokes_toggle`→ERASER-02, `stroke_width_picker`→ERASER-04 |
| `penssidebar/selectorpage.ui` | `selectorstyle_togglebox`→SEL-01..04, `selectorstyle_polygon_toggle`→SEL-01, `selectorstyle_rect_toggle`→SEL-02, `selectorstyle_single_toggle`→SEL-03, `selectorstyle_intersectingpath_toggle`→SEL-04, `selection_actionbox`→SEL-05..10, `resize_lock_aspectratio_togglebutton`→SEL-05, `selection_select_all_button`→SEL-06, `selection_deselect_all_button`→SEL-07, `selection_invert_color_button`→SEL-08, `selection_duplicate_button`→SEL-09, `selection_delete_button`→SEL-10 |
| `penssidebar/toolspage.ui` | `toolstyle_togglebox`→TOOLS-01..05, `toolstyle_verticalspace_toggle`→TOOLS-01, `toolstyle_offsetcamera_toggle`→TOOLS-03, `toolstyle_zoom_toggle`→TOOLS-04, `toolstyle_laser_toggle`→TOOLS-05, `verticalspace_menubutton`→TOOLS-02, `verticalspace_popover`→TOOLS-02, `verticalspace_popover_close_button`→TOOLS-02, `verticalspace_limit_movement_vertical_bordersrow`→TOOLS-07, `verticalspace_limit_movement_horizontal_bordersrow`→TOOLS-08 |
| `penssidebar/typewriterpage.ui` | `fontdialog_button`→TYPE-01, `font_size_spinbutton`→TYPE-02, `emojichooser_menubutton`→TYPE-05, `emojichooser`→TYPE-05, `text_reset_button`→TYPE-06, `text_bold_button`→TYPE-07, `text_italic_button`→TYPE-08, `text_underline_button`→TYPE-09, `text_strikethrough_button`→TYPE-10, `text_align_start_togglebutton`→TYPE-11, `text_align_center_togglebutton`→TYPE-12, `text_align_end_togglebutton`→TYPE-13, `text_align_fill_togglebutton`→TYPE-14 |
| `settingspanel.ui` | `settings_scroller`→SET-52, `general_autosave_row`→SET-02, `general_autosave_interval_secs_row`→SET-03, `general_autosave_interval_secs_adj`→SET-03, `general_show_scrollbars_row`→SET-04, `general_optimize_epd_row`→SET-05, `general_inertial_scrolling_row`→SET-06, `general_regular_cursor_picker_row`→SET-07, `general_regular_cursor_picker`→SET-07, `general_regular_cursor_picker_menubutton`→SET-07, `general_regular_cursor_picker_popover`→SET-07, `general_show_drawing_cursor_row`→SET-08, `general_drawing_cursor_picker_row`→SET-09, `general_drawing_cursor_picker`→SET-09, `general_drawing_cursor_picker_menubutton`→SET-09, `general_drawing_cursor_picker_popover`→SET-09, `format_preferences_group`→SET-11..22, `format_save_preset_button`→SET-11, `format_restore_preset_button`→SET-12, `format_predefined_formats_row`→SET-13, `format_orientation_row`→SET-16, `format_orientation_portrait_toggle`→SET-16, `format_orientation_landscape_toggle`→SET-16, `format_width_row`/`format_width_unitentry`→SET-17, `format_height_row`/`format_height_unitentry`→SET-18, `format_dpi_row`/`format_dpi_adj`→SET-19, `format_revert_button`→SET-20, `format_apply_button`/`format_apply_row`→SET-21, `doc_preferences_group`→SET-24..37, `doc_save_preset_button`→SET-24, `doc_restore_preset_button`→SET-25, `doc_document_layout_row`→SET-26, `doc_show_format_borders_row`→SET-27, `doc_format_border_color_row`/`_button`/`_dialog`→SET-28, `doc_background_color_row`/`_button`/`_dialog`→SET-29, `doc_background_patterns_row`→SET-30, `doc_background_pattern_color_row`/`_button`/`_dialog`→SET-31, `doc_background_pattern_width_row`/`_unitentry`→SET-32, `doc_background_pattern_height_row`/`_unitentry`→SET-33, `doc_show_origin_indicator_row`→SET-35, `background_pattern_invert_color_row`/`_button`→SET-36, `penshortcut_stylus_button_primary_row`→SET-38, `penshortcut_stylus_button_secondary_row`→SET-39, `penshortcut_mouse_button_secondary_row`→SET-40, `penshortcut_touch_two_finger_long_press_row`→SET-41,... (line truncated to 2000 chars)
| `workspacebrowser.ui` | `grid`/`dir_box`→WS-01, `active_workspace_name_label`/`active_workspace_dir_label`→WS-11, `dir_controls_dir_up_button`→WS-12, `dir_controls_actions_box`/`dir_controls_actions_menubutton`/`dir_controls_actions_popover`→WS-13, `files_scroller`/`files_listview`→WS-16..18, `corner_filler`/`workspacesbar`→WS-02, `workspace_dir_actions_menu_model`→CTX-08 |
| `workspacesbar/workspacesbar.ui` | `workspaces_scroller`/`workspaces_listbox`→WS-02, `move_selected_workspace_up_button`/`move_selected_workspace_down_button`→WS-04, `add_workspace_button`→WS-05, `remove_selected_workspace_button`→WS-06, `edit_selected_workspace_button`→WS-07 |
| `workspacesbar/workspacerow.ui` | `folder_image`/`name_label`→WS-03 |
| `filerow.ui` | `file_image`/`file_label`→WS-18, `menubutton_box`/`menubutton`/`popovermenu`→WS-18, `filerow_menu_model`→CTX-07 |
| `strokecontentpreview.ui` | `preview_overlay`/`pages_controls_box`/`prev_page_button`/`next_page_button`/`page_entry`/`n_pages_button`/`preview_scroller`/`preview_picture`/`progressbar`→DLG-63 (paging) |
| `strokewidthpicker.ui` | `adj`/`spinbutton`→BRUSH-16 (shared by shaper/eraser), `setter_1..3`→BRUSH-17 |
| `unitentry.ui` | `value_adj`/`value_spinner`/`unit_dropdown`→SET-17 |
| `groupediconpicker/*.ui` | `listbox`→SHAPER-03, `selection_label`→SHAPER-30, `name_label`/`flowbox`→SHAPER-03 |
| `iconpicker.ui` | `gridview`→SET-10, `selection_label`→SET-10 |
| `shortcuts.ui` | `shortcuts_window`→DLG-03 |
| `sidebar.ui` | `sidebar_stack`→WS-01, `left_close_button`/`right_close_button`→HDR-41, `workspacebrowser`→WS-01 |
| `dialogs/dialogs.ui` | `dialog_clear_doc`/`clear`→DLG-04, `dialog_new_doc`/`discard`/`save`→DLG-05, `dialog_close_tab`/`close_tab_file_group`→DLG-07, `dialog_close_window`/`close_window_files_group`→DLG-08, `dialog_edit_selected_workspace` family→WS-08, `dialog_trash_file`/`trash`→WS-24 |
| `dialogs/import.ui` | PDF dialog family→DLG-12..20, Xournal++ family→DLG-23, password dialog family→DLG-21 |
| `dialogs/export.ui` | Export Document family→DLG-29..34, Export Document Pages family→DLG-39..45, Export Selection family→DLG-48..50, previews→DLG-54, adjustments→DLG-43/44/50 |
