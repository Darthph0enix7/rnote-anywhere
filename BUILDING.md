# Building and testing

The web app and the Android app share the engine in `engine/`. Build the engine first, then the app you want. The original desktop Rnote in `crates/` is not needed to build either of them.

## What you need

- Linux x86_64 and Docker. The engine builds run in a container image; `tools/engine/run.sh` builds it the first time with the Rust toolchain, the Android targets, the WebAssembly target and wasm-bindgen.
- Node.js 22 and npm for the web app.
- JDK 21, the Android SDK (platform 36) and the Android NDK 28.2.13676358 for the Android app. Set `ANDROID_HOME` and `ANDROID_NDK` if they are not in the default place (`$HOME/android-sdk`).
- Python 3 for the small scripts that make sounds, icons and fonts.

## Engine

Run the engine tests and checks in the toolchain image:

```sh
tools/engine/run.sh cargo nextest run
tools/engine/run.sh cargo clippy --all-targets -- -D warnings
```

## Web app

Build the engine for the browser. This writes the WebAssembly package, the fonts and the sounds into `web/src/engine-pkg`:

```sh
tools/engine/build-web.sh
```

Then build the app:

```sh
cd web
npm ci
npm run build
```

The ready site is in `web/dist`. It is a plain folder of files, so any static web server can host it: copy it to Nginx, Caddy, GitHub Pages, Netlify or Cloudflare Pages. Two things matter: the files are served over HTTP or HTTPS (not opened from `file://`) and `.wasm` files are sent as `application/wasm`. Most servers already do that.

To try it before you host it, run `npm run preview` and open the printed address. `npm run dev` starts the development server with hot reload. Both use port 8231 by default; set `RNOTE_WEB_PORT` to change it.

Tests and checks:

```sh
cd web
npm test
npm run check
```

The end to end tests in `web/e2e` run with `npm run test:e2e` and need the Playwright browsers.

## Android app

Build the engine for Android. `arm64-v8a` is for real devices, `x86_64` for the emulator. Without arguments both are built. The libraries are written to `android/app/src/main/jniLibs`, which is not tracked in git:

```sh
tools/engine/build-android.sh arm64-v8a
```

Then build the APK:

```sh
cd android
./gradlew :app:assembleRelease
```

The APK is at `android/app/build/outputs/apk/release/app-release.apk`. `:app:assembleDebug` builds a debug APK in `app/build/outputs/apk/debug/`.

The release build takes the debug keystore (`~/.android/debug.keystore`) so it can be installed by hand and kept updated on one computer. For your own releases, add your own signing config with `signingConfigs` and `buildTypes.release.signingConfig` in `android/app/build.gradle.kts`, and keep that keystore safe: Android only installs an update signed with the same key. Raise `versionCode` for every build you give away.

The app needs Android 10 (API 29) or newer.

### Android tests

Unit tests:

```sh
cd android
./gradlew :app:testDebugUnitTest
```

The device tests run on a virtual tablet (Android 12, x86_64) in Docker:

```sh
tools/android/emulator.sh start
tools/android/test.sh
tools/android/test.sh canvas
tools/android/test.sh ui.window.HeaderTest
```

`tools/android/test.sh` builds the app, installs it and runs the tests on the tablet. Both the emulator and the test script use the Android SDK. Set `APP_SUFFIX=.mybranch` to install a build of another branch next to the others.

## The desktop sources

`crates/`, `meson.build` and `justfile` are the unchanged sources of the original desktop Rnote 0.14.2. They are kept as the reference for behavior and look. Building Rnote for the desktop is described in the upstream repository: https://github.com/flxzt/rnote.
