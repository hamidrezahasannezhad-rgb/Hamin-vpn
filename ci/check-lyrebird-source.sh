#!/usr/bin/env bash
# check-lyrebird-source.sh: run BEFORE compile-pt.sh. Fails unless the pinned lyrebird commit is reachable
# from gitlab.torproject.org and aether/pt-build.sh still pins that same commit. This makes sure
# pt-build.sh never reaches its unverified proxy.golang.org fallback. Aether itself is not modified.
set -euo pipefail
source "$(dirname "$0")/pins.env"
fail(){ echo "::error::$*"; exit 1; }
short="$(grep -oP '^commit="\K[0-9a-f]+' aether/pt-build.sh)" || fail "cannot read lyrebird pin from aether/pt-build.sh"
[[ "$LYREBIRD_COMMIT" == "$short"* ]] || fail "aether/pt-build.sh pins lyrebird $short, expected $LYREBIRD_COMMIT"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
git init -q "$tmp"
git -C "$tmp" fetch -q --depth 1 "$LYREBIRD_REPO" "$LYREBIRD_COMMIT" || fail "lyrebird source unreachable on gitlab.torproject.org; stopping (no fallback allowed)"
[ "$(git -C "$tmp" rev-parse FETCH_HEAD)" = "$LYREBIRD_COMMIT" ] || fail "lyrebird commit mismatch"
echo "lyrebird source OK: $LYREBIRD_REPO @ $LYREBIRD_COMMIT"
