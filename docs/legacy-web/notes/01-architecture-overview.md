# Architecture Overview

## Non-Technical Summary
The Rnote Web port is a zero-server, browser-only vector drawing application. It reads and writes `.rnote` files (gzipped JSON), renders strokes to an HTML5 `<canvas>`, and allows users to draw, erase, shape, and select elements. The entire application runs client-side, matching the look and feel of the original GTK4/Rust desktop app but built with web technologies.

## Technical Implementation

### Core Stack
- **Framework**: Svelte (UI shell, toolbars, popovers)
- **Language**: TypeScript
- **Rendering**: Canvas2D API
- **State Management**: Zustand (vanilla JS stores, bridging Svelte reactivity with core logic)

### Directory Structure
```
src/
├── types/           # Type definitions mirroring Rust's JSON schema
├── engine/          # Pure logic (math, bounds, hit-test, constraint, builders)
├── store/           # Zustand stores (document, tools, history, selection)
├── renderers/       # Canvas2D rendering routines per tool/feature
├── formats/         # .rnote file parsing, decompression, and saving
├── utils/           # Math and color helpers
└── components/      # Svelte UI components (CanvasStage, toolbars)
```

### State Management (Zustand)
We chose Zustand over Svelte's native stores for the core engine because it allows the rendering loop and business logic (which live outside Svelte components) to access and mutate state synchronously without subscribing to observables. Svelte components selectively bind to Zustand state to drive UI updates.

### The Render Loop
Rendering is heavily optimized to avoid redrawing the entire document on every frame during active tool use.
- `CanvasStage.svelte` orchestrates a `requestAnimationFrame` loop (`draw()`).
- Re-renders are triggered by calling `scheduleRedraw()`.
- **Static Canvas Cache**: When drawing with the brush, the background and previously committed strokes are rendered into two offscreen canvases. The main canvas simply composites these static images and draws the live "active" stroke on top. This prevents O(N) rendering costs per frame.

## Lessons Learned & Android Considerations
1. **Data Model Immutability vs Mutation**: The Rust app heavily uses mutation. In the web port, we store the document state in Zustand. We realized that deep-cloning large arrays of strokes on every stroke insertion was killing performance. We implemented **lazy array copying** (only cloning the array when an item is modified, not on every stroke append) and **smart image cloning** (sharing base64 image strings by reference) to save memory and GC pauses. On Android (Kotlin/Java/C++), ensure the data structures avoid deep copies of image blobs.
2. **Canvas Abstraction**: The Rust app uses `piet` and `cairo`. The Web app uses raw Canvas2D. For Android, you will likely use `Canvas` (android.graphics.Canvas) or a Skia-backed engine. Abstracting the rendering calls early (as we did in the `renderers/` folder) makes it easier to swap or optimize the rendering backend without touching business logic.