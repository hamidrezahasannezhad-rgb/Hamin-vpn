#!/usr/bin/env bash
# install-rust.sh: pinned rustup-init (sha256-checked), then the exact Rust toolchain from ci/pins.env.
# The toolchain's channel manifest is checked independently of rustup: pinned sha256 plus a GPG
# signature by the Rust release key (pinned fingerprint and key-file sha256). After install, every
# package hash in the manifest rustup stored is compared with the verified manifest, so rustup can
# only have installed components that the signed manifest lists.
set -euo pipefail
source "$(dirname "$0")/pins.env"
fail(){ echo "::error::$*"; exit 1; }
w="$(mktemp -d)"
dist=https://static.rust-lang.org/dist
curl -fsSL --retry 3 -o "$w/rust-key.asc" https://static.rust-lang.org/rust-key.gpg.ascii
echo "$RUST_SIGNING_KEY_SHA256  $w/rust-key.asc" | sha256sum -c - || fail "Rust signing key file changed"
curl -fsSL --retry 3 -o "$w/channel.toml" "$dist/channel-rust-$RUST_TOOLCHAIN.toml"
curl -fsSL --retry 3 -o "$w/channel.toml.asc" "$dist/channel-rust-$RUST_TOOLCHAIN.toml.asc"
echo "$RUST_CHANNEL_MANIFEST_SHA256  $w/channel.toml" | sha256sum -c - || fail "Rust channel manifest sha256 mismatch"
export GNUPGHOME="$w/gnupg"; mkdir -m 700 "$GNUPGHOME"
gpg -q --import "$w/rust-key.asc"
gpg --status-fd 1 --verify "$w/channel.toml.asc" "$w/channel.toml" 2>/dev/null \
  | grep -q "^\[GNUPG:\] VALIDSIG .* $RUST_SIGNING_KEY_FPR\$" || fail "Rust channel manifest signature invalid"
echo "Rust channel manifest OK: sha256 $RUST_CHANNEL_MANIFEST_SHA256, signed by $RUST_SIGNING_KEY_FPR"

url="https://static.rust-lang.org/rustup/archive/$RUSTUP_VERSION/x86_64-unknown-linux-gnu/rustup-init"
curl -fsSL --retry 3 -o "$w/rustup-init" "$url"
echo "$RUSTUP_INIT_SHA256  $w/rustup-init" | sha256sum -c - || fail "rustup-init sha256 mismatch"
chmod +x "$w/rustup-init"
export RUSTUP_HOME="$RUNNER_TEMP/rustup" CARGO_HOME="$RUNNER_TEMP/cargo"
# rustfmt is required by the Aether build: boring-sys 5.3.0 runs bindgen, which formats bindings.rs
# with `rustfmt` and silently falls back to unformatted output when rustfmt is missing. boring-sys then
# cannot find "ERR_LIB_SSL:" in the unformatted text and guesses `_bindgen_ty_1` for ErrLib, which is
# wrong on armeabi-v7a, x86_64 and x86 (error E0432). rustfmt comes from the same signed channel manifest.
"$w/rustup-init" -y --no-modify-path --profile minimal --component rustfmt --default-toolchain "$RUST_TOOLCHAIN" \
  --target aarch64-linux-android --target armv7-linux-androideabi --target x86_64-linux-android

stored="$(ls "$RUSTUP_HOME"/toolchains/"$RUST_TOOLCHAIN"-*/lib/rustlib/multirust-channel-manifest.toml)"
python3 - "$w/channel.toml" "$stored" <<'PY' || fail "rustup's manifest differs from the verified signed manifest"
import sys, tomllib
ref = tomllib.load(open(sys.argv[1], "rb"))["pkg"]
got = tomllib.load(open(sys.argv[2], "rb"))["pkg"]
n = 0
for pkg, p in got.items():
    for tgt, t in p.get("target", {}).items():
        r = ref.get(pkg, {}).get("target", {}).get(tgt)
        for k in ("hash", "xz_hash"):
            if t.get(k):
                if r is None or r.get(k) != t[k]:
                    sys.exit(f"mismatch {pkg} {tgt} {k}")
                n += 1
print(f"rustup stored manifest matches signed manifest ({n} hashes)")
PY
echo "RUSTUP_HOME=$RUSTUP_HOME" >> "$GITHUB_ENV"; echo "CARGO_HOME=$CARGO_HOME" >> "$GITHUB_ENV"
echo "$CARGO_HOME/bin" >> "$GITHUB_PATH"
"$CARGO_HOME/bin/rustc" --version
# Fail closed if rustfmt is missing or not from the pinned toolchain (bindgen would degrade silently).
fmt_ver="$("$CARGO_HOME/bin/rustfmt" --version)" || fail "rustfmt not installed; bindgen output would be unformatted"
rustc_hash="$("$CARGO_HOME/bin/rustc" --version | sed -n 's/^rustc [^ ]* (\([0-9a-f]*\) .*/\1/p')"
[ "${#rustc_hash}" -ge 7 ] || fail "cannot read rustc commit hash; refusing an empty rustfmt match"
case "$fmt_ver" in *"$rustc_hash"*) echo "$fmt_ver" ;; *) fail "rustfmt ($fmt_ver) is not from rustc $rustc_hash";; esac
echo "RUSTFMT=$CARGO_HOME/bin/rustfmt" >> "$GITHUB_ENV"
rm -rf "$w"
