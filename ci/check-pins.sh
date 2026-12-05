#!/usr/bin/env bash
# check-pins.sh: fails if the checked-out tree or submodules differ from the pins.
set -euo pipefail
source "$(dirname "$0")/pins.env"
fail(){ echo "::error::$*"; exit 1; }
git merge-base --is-ancestor "$PATTNG_COMMIT" HEAD || fail "PattNG base $PATTNG_COMMIT is not in history"
[ "$(git -C AndroidLibXrayLite rev-parse HEAD)" = "$PIN_ANDROIDLIBXRAYLITE" ] || fail "AndroidLibXrayLite not at pin"
[[ "$(git -C aether rev-parse HEAD)" == $PIN_AETHER_PREFIX* ]] || fail "aether not at pin"
[[ "$(git -C hev-socks5-tunnel rev-parse HEAD)" == $PIN_HEV_PREFIX* ]] || fail "hev-socks5-tunnel not at pin"
git -C aether diff --quiet HEAD || fail "aether working tree modified (Aether must stay untouched)"
grep -q "$XRAY_GOSUM_H1" AndroidLibXrayLite/go.sum || fail "patched xray-core hash missing from go.sum"
echo "pins OK: pattng-base=$PATTNG_COMMIT libxraylite=$PIN_ANDROIDLIBXRAYLITE aether=$(git -C aether rev-parse HEAD) hev=$(git -C hev-socks5-tunnel rev-parse HEAD)"
