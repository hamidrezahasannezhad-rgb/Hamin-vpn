#!/usr/bin/env bash
# fetch-geo.sh <outdir>: downloads geo data from fixed release URLs only, verifies sha256, fails on mismatch.
set -euo pipefail
out=$1; mkdir -p "$out"
here=$(cd "$(dirname "$0")" && pwd)
while read -r sum name url; do
  [ -z "$sum" ] && continue
  curl -fsSL --retry 3 -o "$out/$name" "$url"
  echo "$sum  $out/$name" | sha256sum -c -
done < "$here/geo.sha256"
