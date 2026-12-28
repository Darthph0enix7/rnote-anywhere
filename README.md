<p align="center">
  <img src="misc/assets/rnote-anywhere.svg" width="128" alt="The Rnote logo with a red ink stroke">
</p>

# Rnote for the web and Android

Rnote is an open source vector based drawing app for sketching, handwritten notes and for annotating documents and pictures. It is made for tablets and stylus input.

This repository is an independent port of Rnote to the web browser and to Android. It follows the original desktop app: the same file format, the same pens, shapes, colors and settings, and the same look of the interface. You can start a note on your computer, keep writing on a tablet and pick it up again in the browser. The notes stay plain `.rnote` files.

The original Rnote for Linux, Windows and macOS is maintained by flxzt and its contributors at [flxzt/rnote](https://github.com/flxzt/rnote). The project website is [rnote.flxzt.net](https://rnote.flxzt.net). This port is not an official part of the upstream project and is not endorsed by the upstream maintainers.

## Screenshots

| Android | Web |
| --- | --- |
| <img src="docs/android/screenshots/android-main.png" width="420" alt="The Android app"> | <img src="docs/web/screenshots/1280x800-light-main.png" width="420" alt="The web app on a desktop browser"> |
| <img src="docs/android/screenshots/android-brush-config.png" width="420" alt="The brush configuration in the Android app"> | <img src="docs/web/screenshots/390x844-light-main.png" width="140" alt="The web app on a phone"> |

## The apps

### Android

The Android app is a native app written in Kotlin with Jetpack Compose. It is made for tablets and a stylus and runs on Android 10 (API 29) and newer. It does not need Google services.

- Pen, eraser, shapes, typewriter, selector and the tools pen, with pressure, pen side buttons and the actions they can be given
- Gestures, touch drawing and palm handling: contacts of a palm are ignored so they cannot trigger undo or switch the pen
- Notes in tabs, workspaces and folders, saving dialogs, automatic saving and recovery of unsaved work
- Opening `.rnote` files and files handed over from other apps, importing PDFs and images, exporting pages as PDF, SVG, PNG or JPEG, and printing
- Import of Xournal++ notes
- The settings of the desktop app, the pen configuration popovers, pen sounds, cursors, themes and the left handed layout
- A pen test that reports pressure, tilt, buttons and the latest pen events, for tablets whose pen behaves in its own way

### Web

The web app runs in a browser on a computer, a tablet and a phone. It is the same editor with a mouse, a finger or a stylus.

- Notes, tabs, workspaces, pages and the page panel, all pens and their settings
- Import and export, opening and saving notes, PDF import
- Light and dark themes, keyboard shortcuts
- It can be built and hosted on any static web server, see [BUILDING.md](BUILDING.md)

## How it is made

The two apps share their engine, so a note looks the same in both of them and on the desktop app.

- `engine/` holds a new Rust engine, derived from the engine and composition crates of Rnote 0.14.2. It does not use GTK, GLib, Cairo or Pango. Everything it draws reaches an app as a list of plain numbers, which the app replays with its own canvas. It is compiled to a shared library for Android and to WebAssembly for the browser.
- `web/` is the web app, Svelte 5 and TypeScript, with a Canvas 2D renderer.
- `android/` is the Android app, Kotlin and Jetpack Compose, with a tiled renderer on hardware canvases.
- `crates/` holds the unchanged sources of the original desktop Rnote 0.14.2, kept as the reference for behavior and look.
- `tools/` holds the scripts that build and test the engine and the apps, and `docs/` holds the documentation.

Read [ARCHITECTURE.md](ARCHITECTURE.md) for the full picture and [docs/README.md](docs/README.md) for all documents.

## Download and install

### Android

Download `rnote-android-0.1.3.apk` from the [latest release](https://github.com/Darthph0enix7/rnote-anywhere/releases/latest). Copy it to the tablet, open it in the browser downloads or the file manager and allow the installation from that app. With a computer at hand you can also run `adb install rnote-android-0.1.3.apk`.

The APK is signed with an Android development key, so it installs by hand and can be updated from one build to the next as long as that key stays the same. It is not a Play Store build. An update built with another key has to be installed after uninstalling the app, which removes the notes stored inside the app. Notes in workspaces on shared storage are not touched.

Android 10 (API 29) or newer is needed. HarmonyOS 3 runs Android apps, so tablets with it can install the app. Do not update a Huawei tablet to HarmonyOS NEXT, it has no Android support.

### Web

There is no hosted copy in this repository. Build the app and put the contents of `web/dist` on any static web server. The steps are in [BUILDING.md](BUILDING.md).

## Building and testing

Everything needed to build the engine, the web app and the Android app, and to run their tests, is described in [BUILDING.md](BUILDING.md).

## Contributing

Issues, ideas and pull requests are welcome, see [CONTRIBUTING.md](CONTRIBUTING.md). The port will be presented to the upstream maintainers; the draft of that message and the channels for it are in [docs/UPSTREAM.md](docs/UPSTREAM.md).

## Credits

- Rnote by flxzt and its contributors. The name, the logo and the desktop sources in `crates/` come from the original project. This port's icon is the same logo with the ink stroke recoloured red, to tell the unofficial port apart from the original app.
- The engine is derived from the Rnote engine and composition crates.
- The fonts in `engine/crates/ink-text/fonts` are Noto Sans CJK, Noto Emoji, OpenDyslexic, Source Sans 3, Source Code Pro and others, each under its own font license.
- The pen and tool icons are the icons of Rnote, adapted for the web and Android interfaces.

## License

Rnote is available under the GPL-3.0-or-later, and so is this port. See [LICENSE](LICENSE).
