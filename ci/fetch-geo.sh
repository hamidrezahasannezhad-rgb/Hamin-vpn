#!/usr/bin/env bash
# fetch-geo.sh <outdir>: stages the vendored geo snapshot from ci/geo/ into <outdir>.
# No network access. Every file listed in ci/geo.sha256 must exist in ci/geo/ and match
# its pinned sha256 before it is copied; any missing file or mismatch fails the build.
# The third column of ci/geo.sha256 is the provenance URL only and is never fetched.
# Snapshot: 2026-12-06 (see ci/geo/PROVENANCE.md).
set -euo pipefail
[ $# -eq 1 ] || { echo "usage: $0 <outdir>" >&2; exit 2; }
out=$1
here=$(cd "$(dirname "$0")" && pwd)
src="$here/geo"
list="$here/geo.sha256"
n=0
while read -r sum name _url; do
  [ -z "${sum:-}" ] && continue
  case "$sum" in \#*) continue;; esac
  [[ "$sum" =~ ^[0-9a-f]{64}$ ]] || { echo "::error::bad sha256 for $name in geo.sha256" >&2; exit 1; }
  [[ "$name" =~ ^[A-Za-z0-9._-]+$ ]] || { echo "::error::bad file name '$name' in geo.sha256" >&2; exit 1; }
  f="$src/$name"
  [ -f "$f" ] && [ ! -L "$f" ] || { echo "::error::vendored geo file missing: ci/geo/$name" >&2; exit 1; }
  echo "$sum  $f" | sha256sum -c - || { echo "::error::sha256 mismatch: ci/geo/$name" >&2; exit 1; }
  n=$((n+1))
done < "$list"
[ "$n" -eq 3 ] || { echo "::error::expected 3 geo entries, found $n" >&2; exit 1; }
mkdir -p "$out"
while read -r sum name _url; do
  [ -z "${sum:-}" ] && continue
  case "$sum" in \#*) continue;; esac
  cp -- "$src/$name" "$out/$name"
  echo "$sum  $out/$name" | sha256sum -c -
done < "$list"
