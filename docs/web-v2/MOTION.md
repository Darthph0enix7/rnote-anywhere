# Motion

Shared by the web app and the later Android app. The web values are the custom properties in `web/src/app.css`.

| What | Time | Curve | Source |
| --- | --- | --- | --- |
| Sidebar in and out | 300 ms until settled | spring: damping ratio 1, mass 0.5, stiffness 500 | libadwaita `AdwOverlaySplitView` |
| Left bar when the tool changes | 300 ms, slides left or right by the order of the tools | cubic ease-out | `penssidebar.ui`, `GtkStack` |
| Tab overview | 400 ms, the page shrinks into its card and grows out of it | `cubic-bezier(0.25, 0.1, 0.25, 1)` | libadwaita `AdwTabOverview` |
| Tab opens, closes, resizes | 200 ms | same as the overview | libadwaita `AdwTabBox`, `AdwTabGrid` |
| Tab is reordered | 250 ms | same as the overview | libadwaita `AdwTabBox` |
| Highlight of a button | 200 ms | `cubic-bezier(0.25, 0.46, 0.45, 0.94)` | `style.css` |

The libadwaita values were read from its source by a research agent, not measured in the running app.

Rules:
- Content is there from the first frame. Nothing is loaded because a panel opens.
- Next to the page, the sidebar and the page move together. Over the page, only the sidebar moves.
- The drawing area is resized once per animation, and drawn in the same frame.
- Input is never blocked by an animation. With reduced motion everything changes at once.
