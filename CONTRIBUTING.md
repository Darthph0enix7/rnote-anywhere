# Contributing

Thank you for your interest in Rnote for the web and Android. Bug reports, ideas and pull requests are welcome.

This project is an independent port of the original desktop Rnote (https://github.com/flxzt/rnote). The behavior, the wording and the look follow the original app and the files under `crates/`, which are kept unchanged. If something differs from the desktop app, it is probably a bug in this port.

## Reporting a bug

Please open an issue and tell us:

- which app it is, the web app or the Android app
- the version of the app. On Android this is in Settings, Please also name the APK (for example `rnote-android-0.1.3.apk`)
- on Android: the tablet, its Android or HarmonyOS version and, for pen problems, the stylus you use
- what you did, what you expected and what happened instead
- a screenshot or a short screen recording when it helps

For a pen that misses strokes, switches the tool by itself or reports the wrong pressure or buttons, open **Settings > Pen Test**, reproduce the problem and press **Copy**. Paste the text into the issue. It records the latest pen events with their tool, contact size and buttons.

The issue template asks for the same details.

## Pull requests

- Fork the repository, make a branch and keep the commits focused.
- Match the style of the file you edit. Kotlin code follows the existing Compose components and theme values, the web app its Svelte components and CSS variables, the engine is formatted with `cargo fmt`.
- Run the checks that belong to your change:
  - engine: `tools/engine/run.sh cargo nextest run` and `tools/engine/run.sh cargo clippy --all-targets -- -D warnings`
  - web: `cd web && npm test && npm run check`
  - Android: `cd android && ./gradlew :app:testDebugUnitTest` and the device tests through `tools/android/test.sh` (see [BUILDING.md](BUILDING.md))
- Add or update a test when you fix a bug or add a feature.
- Explain in the pull request what changed and why. Screenshots are welcome for changes to the interface.
- By contributing you agree that your contribution is licensed under the GPL-3.0-or-later, like the rest of the project.

Changes to the original desktop Rnote do not belong here. They go to the upstream repository.

## Talking to the upstream project

We would like this port to be known to the upstream maintainers and are preparing a short message for them. The channels, what to say and the current draft are in [docs/UPSTREAM.md](docs/UPSTREAM.md). Please do not open issues in the upstream tracker for problems with this port.

## Code of conduct

Be kind and patient. Assume good intentions. Discuss the code and the behavior, not the person.
