# Dockerized `rnote-cli` (verification tooling)

This directory builds the **upstream** `rnote-cli` binary inside Docker so we
can verify `.rnote` files against the real loader without installing Rust or
GTK on the host. It is verification tooling, not application code.

## What it builds

- Source: the unmodified Rust workspace in this repository (`crates/rnote-*`),
  pinned by `Cargo.lock`.
- Crate: only `-p rnote-cli` (`--locked`), release profile.
- Features: default `rnote-engine` features (the `cli` feature). **No GTK4 and
  no ALSA** are required; native libraries are cairo, pango, gdk-pixbuf, glib,
  gio and librsvg.
- Toolchain: **Rust 1.95 on Debian trixie**. The workspace declares
  `rust-version = 1.89`, but the pinned `hayro` git revision pulls in
  `vello_*` crates that require rustc 1.92, and upstream CI pins 1.95.
  Debian trixie (not bookworm) is required because `cairo-rs` enables the
  `v1_18` feature: cairo >= 1.18 (trixie ships 1.18.4; bookworm ships 1.16.0).
- System dependencies were taken from `justfile`'s `prerequisites` recipe
  (Debian/Ubuntu branch) minus the GTK/Adwaita/ALSA packages that the CLI
  feature does not pull in.
- Debug info and LTO are disabled via environment variables
  (`CARGO_PROFILE_RELEASE_DEBUG=false`, `CARGO_PROFILE_RELEASE_LTO=off`, ...)
  rather than by editing the manifest.

## Build context

This host runs the Docker **legacy** builder (no buildx / BuildKit), which
only honors a `.dockerignore` at the context root and therefore cannot apply
a Dockerfile-specific ignore file while using the repository root as context.
To keep the build context small anyway, the wrapper **stages** a minimal
context (only `Cargo.toml`, `Cargo.lock`, and `crates/`) into a temporary
directory and builds from there. The whole repository (including `.git`,
`docs`, `misc`) is never sent to the daemon.

## Build the image

The wrapper builds the image automatically on first use. To build manually:

```bash
cd /home/adam/rnote && tools/rnote-cli/rnote-cli.sh --version
```

## Use the wrapper

```bash
tools/rnote-cli/rnote-cli.sh --version
tools/rnote-cli/rnote-cli.sh test misc/file-tests/v0-9-0-test.rnote
```

The wrapper mounts the current directory at `/work`, runs as the calling
user's uid/gid, and forwards all arguments to `rnote-cli`. Relative file paths
therefore resolve against the directory you invoke it from, and any files it
writes are owned by you. Override the image name with `RNOTE_CLI_IMAGE`.

## Notes

- The `rnote-ui` crate is not built; its sources are copied only so the
  workspace manifest resolves (all four workspace members are present in the
  staging context).
