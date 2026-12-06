#!/usr/bin/env bash
# prepare-lyrebird.sh: run BEFORE compile-pt.sh. Fetches the exact pinned lyrebird commit from
# gitlab.torproject.org into a local mirror, verifies the commit id and the sha256 of every source
# file (ci/manifests/lyrebird.sha256), verifies its Go module dependencies against its go.sum, and
# writes an env file that makes aether/pt-build.sh clone ONLY from that verified mirror (git
# url.insteadOf) and puts a curl guard first on PATH that refuses proxy.golang.org. pt-build.sh's
# clone therefore cannot fail and its proxy fallback cannot download anything.
# Aether's pt-build.sh and the submodule pointer are not modified.
set -euo pipefail
source "$(dirname "$0")/pins.env"
fail(){ echo "::error::$*"; exit 1; }
root="$(pwd)"
short="$(grep -oP '^commit="\K[0-9a-f]+' aether/pt-build.sh)" || fail "cannot read lyrebird pin from aether/pt-build.sh"
[[ "$LYREBIRD_COMMIT" == "$short"* ]] || fail "aether/pt-build.sh pins lyrebird $short, expected $LYREBIRD_COMMIT"
grep -q "^repo=\"https://\$module.git\"" aether/pt-build.sh || fail "aether/pt-build.sh clone URL changed"

base="${RUNNER_TEMP:-/tmp}/lyrebird-verified"; rm -rf "$base"; mkdir -p "$base"
mirror="$base/mirror.git"
git init -q --bare "$mirror"
GIT_TERMINAL_PROMPT=0 git -C "$mirror" fetch -q --depth 1 "$LYREBIRD_REPO" "$LYREBIRD_COMMIT" \
  || fail "lyrebird source unavailable on gitlab.torproject.org; stopping before compilation (no fallback allowed)"
[ "$(git -C "$mirror" rev-parse FETCH_HEAD)" = "$LYREBIRD_COMMIT" ] || fail "lyrebird commit mismatch"
git -C "$mirror" update-ref refs/heads/pinned "$LYREBIRD_COMMIT"
git -C "$mirror" symbolic-ref HEAD refs/heads/pinned

co="$base/checkout"
git clone -q "$mirror" "$co"
[ "$(git -C "$co" rev-parse HEAD)" = "$LYREBIRD_COMMIT" ] || fail "lyrebird checkout mismatch"
bash "$root/ci/content-manifest.sh" "$co" > "$base/manifest" || fail "lyrebird content manifest failed"
diff -u "$root/ci/manifests/lyrebird.sha256" "$base/manifest" >&2 || fail "lyrebird file content differs from ci/manifests/lyrebird.sha256"
[ "$(sha256sum < "$base/manifest" | cut -d' ' -f1)" = "$LYREBIRD_MANIFEST_SHA256" ] || fail "lyrebird manifest sha256 mismatch"
(cd "$co" && GOFLAGS=-mod=readonly go mod download && go mod verify) || fail "lyrebird Go dependencies failed go.sum verification"

guard="$base/guard"; mkdir -p "$guard"
cat > "$guard/curl" <<'G'
#!/usr/bin/env bash
for a in "$@"; do case "$a" in *proxy.golang.org*) echo "::error::blocked unverified download: $a" >&2; exit 97;; esac; done
exec /usr/bin/curl "$@"
G
chmod +x "$guard/curl"
cat > "$base/env" <<E
export GIT_TERMINAL_PROMPT=0
export GIT_CONFIG_COUNT=1
export GIT_CONFIG_KEY_0='url.file://$mirror.insteadOf'
export GIT_CONFIG_VALUE_0='$LYREBIRD_REPO'
export PATH='$guard':"\$PATH"
export GOFLAGS=-mod=readonly
E
echo "lyrebird source OK: $LYREBIRD_REPO @ $LYREBIRD_COMMIT, manifest $LYREBIRD_MANIFEST_SHA256"
echo "LYREBIRD_ENV=$base/env" >> "${GITHUB_ENV:-/dev/null}"
