# syntax=docker/dockerfile:1
#
# Build a standalone `rnote-cli` binary from the upstream Rust workspace.
#
# Toolchain: the workspace declares rust-version 1.89, but the pinned `hayro`
# git revision pulls in vello_* crates that require rustc 1.92; upstream CI
# pins Rust 1.95, so this image uses the same major toolchain. Debian trixie
# is used because cairo-rs enables the `v1_18` feature and requires
# cairo >= 1.18 (trixie ships 1.18.4; bookworm ships 1.16.0).
#
# Only -p rnote-cli is built, with rnote-engine's default feature set (no
# gtk4 / no rodio). Native libraries needed by the engine's CLI-capable path:
#   cairo + pango + gdk-pixbuf (piet-cairo, cairo-rs),
#   glib + gobject + gio (glib/gio crates),
#   librsvg (librsvg crate, SVG rendering).
# No GTK4 and no ALSA are required for the `cli` feature.
#
# Debug info and LTO are disabled purely through the environment (the
# workspace manifest sets debug=true and lto="fat" for release).

# ---- builder -----------------------------------------------------------------
FROM rust:1.95-trixie AS builder

ENV CARGO_TERM_COLOR=always \
    CARGO_PROFILE_RELEASE_DEBUG=false \
    CARGO_PROFILE_RELEASE_STRIP=symbols \
    CARGO_PROFILE_RELEASE_LTO=off \
    CARGO_PROFILE_RELEASE_OPT_LEVEL=2 \
    CARGO_PROFILE_RELEASE_CODEGEN_UNITS=16 \
    CARGO_INCREMENTAL=0 \
    RUSTFLAGS="-C debuginfo=0"

RUN apt-get update && apt-get install -y --no-install-recommends \
        pkg-config \
        libcairo2-dev \
        libpango1.0-dev \
        libgdk-pixbuf-2.0-dev \
        libglib2.0-dev \
        librsvg2-dev \
        libfreetype-dev \
        libfontconfig1-dev \
        ca-certificates \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /src

# The build context is staged by the wrapper and contains only the Rust
# workspace (Cargo.toml, Cargo.lock, crates/).
COPY Cargo.toml Cargo.lock ./
COPY crates/rnote-compose crates/rnote-compose
COPY crates/rnote-engine crates/rnote-engine
COPY crates/rnote-cli crates/rnote-cli
COPY crates/rnote-ui crates/rnote-ui

# Build only the CLI binary, release profile, locked dependencies.
RUN cargo build --locked --release -p rnote-cli

# ---- runtime -----------------------------------------------------------------
FROM debian:trixie-slim AS runtime

# Runtime shared libraries for the CLI binary.
RUN apt-get update && apt-get install -y --no-install-recommends \
        libcairo2 \
        libpango-1.0-0 \
        libpangoft2-1.0-0 \
        libpangocairo-1.0-0 \
        libgdk-pixbuf-2.0-0 \
        libglib2.0-0 \
        libgio-2.0-0 \
        libgobject-2.0-0 \
        librsvg2-2 \
        libfreetype6 \
        libfontconfig1 \
        fontconfig \
        fonts-dejavu-core \
        ca-certificates \
    && rm -rf /var/lib/apt/lists/*

COPY --from=builder /src/target/release/rnote-cli /usr/local/bin/rnote-cli

# The wrapper mounts the caller's working directory at /work and runs as the
# calling uid/gid so outputs are owned by the caller.
WORKDIR /work

ENTRYPOINT ["/usr/local/bin/rnote-cli"]
