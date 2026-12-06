#!/usr/bin/env bash
# install-rust.sh: pinned rustup-init (sha256-checked), then the exact Rust toolchain from ci/pins.env.
# Toolchain components are verified by rustup against the signed channel manifest.
set -euo pipefail
source "$(dirname "$0")/pins.env"
url="https://static.rust-lang.org/rustup/archive/$RUSTUP_VERSION/x86_64-unknown-linux-gnu/rustup-init"
curl -fsSL --retry 3 -o /tmp/rustup-init "$url"
echo "$RUSTUP_INIT_SHA256  /tmp/rustup-init" | sha256sum -c -
chmod +x /tmp/rustup-init
export RUSTUP_HOME="$RUNNER_TEMP/rustup" CARGO_HOME="$RUNNER_TEMP/cargo"
/tmp/rustup-init -y --no-modify-path --profile minimal --default-toolchain "$RUST_TOOLCHAIN" \
  --target aarch64-linux-android --target armv7-linux-androideabi --target x86_64-linux-android
echo "RUSTUP_HOME=$RUSTUP_HOME" >> "$GITHUB_ENV"; echo "CARGO_HOME=$CARGO_HOME" >> "$GITHUB_ENV"
echo "$CARGO_HOME/bin" >> "$GITHUB_PATH"
"$CARGO_HOME/bin/rustc" --version
