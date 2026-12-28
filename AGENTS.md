# AGENTS

Repository development notes. Read `ARCHITECTURE.md`, `STRUCTURE.md` and `docs/README.md` first.

## Where things live

- `engine/`: the shared Rust engine, a separate Cargo workspace with crates `ink-compose`, `ink-engine`, `ink-text`, `ink-export`, `ink-pdf`, `ink-transfer`, `ink-android`, `ink-web`, `ink-web-transfer`. `engine/README.md` has the engine rules and commands.
- `web/`: the web app, Svelte 5, TypeScript and Vite, using the engine as WebAssembly. See `docs/web/ARCHITECTURE.md`.
- `android/`: the Android app, Kotlin and Jetpack Compose, package `com.rnote.android`. See `docs/android/ARCHITECTURE.md`.
- `crates/`: upstream desktop Rnote 0.14.2 sources (`rnote-compose`, `rnote-engine`, `rnote-ui`, `rnote-cli`). They are the behavioural reference and are not modified by the apps. Build them with Meson and `just` as upstream describes.
- `docs/`: documentation index in `docs/README.md`. `docs/web/` and `docs/android/` describe the apps; the other `docs/*.md` files describe the upstream desktop sources in `crates/`.
- `tools/`: build and check scripts. `tools/engine/`, `tools/android/`, `tools/rnote-cli/`, `tools/compare-pages/`, `tools/matrix/`.
- `misc/`: fixtures and assets. `misc/file-tests/*.rnote` and `misc/examples/example.rnote` are used by tests.

## Build and run

The engine builds run in Docker and need nothing installed on the host:

```sh
tools/engine/run.sh cargo nextest run
tools/engine/run.sh cargo clippy --all-targets -- -D warnings
tools/engine/run.sh cargo test --manifest-path parity/Cargo.toml
```

Web app:

```sh
tools/engine/build-web.sh      # writes the generated package to web/src/engine-pkg
cd web
npm install                    # once
npm run dev                    # development server
npm run build
npm run check
npm test                       # Vitest
npm run test:e2e               # Playwright
```

Android app:

```sh
tools/engine/build-android.sh [arm64-v8a] [x86_64]   # writes generated jniLibs
cd android
./gradlew :app:assembleDebug
```

Set `JAVA_HOME` to a JDK 21 and `ANDROID_HOME` to the Android SDK before Gradle. Release builds use `./gradlew :app:assembleRelease` and write `android/app/build/outputs/apk/release/app-release.apk`. Updates must be signed with the same key, otherwise the app has to be uninstalled first and notes stored inside it are lost. Raise `versionCode` for every release.

`web/src/engine-pkg`, `android/app/src/main/jniLibs` and `engine/target` are generated and not committed.

## Tests and checks

- Engine: `tools/engine/run.sh cargo nextest run` (or `cargo test` when nextest is not available). Upstream file compatibility: `tools/rnote-cli/rnote-cli.sh test <file>`.
- Parity and matrix checks compare the new engine with the upstream crates: see `engine/parity/README.md` and `engine/matrix/README.md`.
- Android device tests run on the shared virtual tablet (Android 12, 2560x1600). From the root of your working copy use `APP_SUFFIX=.<name> tools/android/test.sh <package or class>`. The suffix keeps the test app and its documents provider apart from those of other working copies. Never run `adb install` or `am instrument` directly, and never stop or reconfigure the shared emulator.
- Upstream desktop checks (from the root, mirroring desktop CI): `just fmt-check`, `just build`, `just install`, `just test`, `just test-file-compatibility`, `just lint`.

## Working rules

- Work only in your own git worktree on your own branch. Do not switch branches, merge, push, or edit files outside your task. The lead merges.
- Do not modify `crates/`, `meson.build`, `justfile`, root `Cargo.toml`, `Cargo.lock` or anything else from upstream unless the task is specifically about the desktop build.
- Write docs in plain short English, matching the apps. Use no em dashes or en dashes.
- Settings are JSON with the field names of desktop Rnote (`web/src/editor/config.ts`). Unknown fields must survive a round trip.
- Seeds are `u64` values above the safe JavaScript integer range. Parse and save `.rnote` files in Rust, never with `JSON.parse` in a page.
- The engine never reads a clock; callers pass time in. It has no GTK, Cairo, Pango or GLib dependency.
- Brush strokes are always drawn with rounded ends; the stored `line_cap` does not change that. The eraser ignores text and images. The engine clamps the camera.
- Pen side button actions and the two-finger long press action live only in the engine configuration (`pens.shortcuts`), not in app settings.
- Android: a Compose element without pointer input lets touches through to the page. Anything floating over the page must keep its touches. Compare positions and bounds in window coordinates only (`boundsInWindow`).
- Android: a number field must hand over its typed value when it loses focus and before a button like Apply or Export acts, not only with Done. Closing a question with X, Back or a tap outside must never choose an answer that loses work.
- Android: every late answer (listing, trash, preview, thumbnail) must be checked against what is shown now before it is written into state.
- Never stop or change the web service; never write to `web/dist`.
