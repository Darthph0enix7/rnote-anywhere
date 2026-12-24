# Toolchain for the Web v2 engine: native tests, WASM and Android type checks.
# Rust matches the version upstream CI uses (see .github/workflows/ci.yml).
FROM rust:1.95-trixie

# Cairo, Pango and friends are only needed by the tests that compare our engine
# with upstream rnote-compose. The engine itself must not depend on them.
RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        pkg-config libcairo2-dev libpango1.0-dev libglib2.0-dev \
    && rm -rf /var/lib/apt/lists/*

RUN rustup target add wasm32-unknown-unknown aarch64-linux-android \
    && rustup component add clippy rustfmt

# The wasm-bindgen crate in engine/Cargo.toml must be pinned to this version.
RUN cargo install --locked wasm-bindgen-cli --version 0.2.130 \
    && cargo install --locked cargo-nextest --version 0.9.154 \
    && rm -rf /usr/local/cargo/registry /usr/local/cargo/git
