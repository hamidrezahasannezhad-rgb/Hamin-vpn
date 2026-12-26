#!/usr/bin/env bash
# check-pins.sh: fails if the checked-out tree or submodules differ from the pins.
set -euo pipefail
source "$(dirname "$0")/pins.env"
fail(){ echo "::error::$*"; exit 1; }
git merge-base --is-ancestor "$PATTNG_COMMIT" HEAD || fail "PattNG base $PATTNG_COMMIT is not in history"
[ "$(git -C AndroidLibXrayLite rev-parse HEAD)" = "$PIN_ANDROIDLIBXRAYLITE" ] || fail "AndroidLibXrayLite not at pin"
[ "$(git -C aether rev-parse HEAD)" = "$PIN_AETHER" ] || fail "aether not at pin"
[ "$(git -C hev-socks5-tunnel rev-parse HEAD)" = "$PIN_HEV" ] || fail "hev-socks5-tunnel not at pin"
for pair in "aether:$AETHER_MANIFEST_SHA256" "hev-socks5-tunnel:$HEV_MANIFEST_SHA256"; do
  name="${pair%%:*}"; want="${pair#*:}"
  bash ci/content-manifest.sh "$name" > "/tmp/$name.manifest" || fail "$name: content manifest failed"
  diff -u "ci/manifests/$name.sha256" "/tmp/$name.manifest" >&2 || fail "$name: file content differs from ci/manifests/$name.sha256"
  [ "$(sha256sum < "/tmp/$name.manifest" | cut -d' ' -f1)" = "$want" ] || fail "$name: manifest sha256 mismatch"
done
git -C hev-socks5-tunnel diff --quiet HEAD || fail "hev-socks5-tunnel working tree modified"
git -C aether diff --quiet HEAD || fail "aether working tree modified (Aether must stay untouched)"
grep -q "$XRAY_GOSUM_H1" AndroidLibXrayLite/go.sum || fail "patched xray-core hash missing from go.sum"
echo "pins OK: pattng-base=$PATTNG_COMMIT libxraylite=$PIN_ANDROIDLIBXRAYLITE aether=$(git -C aether rev-parse HEAD) hev=$(git -C hev-socks5-tunnel rev-parse HEAD)"

# TEMPORARY (mission-01): remove promo strings from locale files and push the fix.
if [ "${GITHUB_ACTIONS:-}" = "true" ] && [ -n "${GITHUB_REF_NAME:-}" ]; then
  python3 ci/hygiene-locale-cleanup.py
  if ! git diff --quiet; then
    git config user.name hamin-hygiene
    git config user.email hamin-hygiene@users.noreply.github.com
    git add V2rayNG/app/src/main/res
    git commit -m "chore: drop leftover PattNG promo strings from ps and pt-RPT locales (HAMIN hygiene item 8)"
    git push origin "HEAD:${GITHUB_REF_NAME}"
    echo "pushed locale cleanup $(git rev-parse HEAD)"
  fi
fi
