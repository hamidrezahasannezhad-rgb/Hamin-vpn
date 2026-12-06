#!/usr/bin/env bash
# content-manifest.sh DIR: prints one line per tracked file in the git checkout DIR, nested submodules
# included: "<sha256 of content> <f|l> <relative path>", sorted bytewise (LC_ALL=C), LF line ends.
# f = regular file (sha256 of its bytes), l = symlink (sha256 of its target string).
# Fails if any nested submodule is not checked out, so nothing can be skipped silently.
set -euo pipefail
export LC_ALL=C
cd "$1"
if git submodule status --recursive | grep -q '^[-+U]'; then
  echo "content-manifest: nested submodule missing or not at its pinned commit in $1" >&2; exit 1
fi
git ls-files --recurse-submodules -z | sort -z | while IFS= read -r -d '' f; do
  if [ -L "$f" ]; then
    h="$(printf '%s' "$(readlink "$f")" | sha256sum)"; t=l
  elif [ -f "$f" ]; then
    h="$(sha256sum < "$f")"; t=f
  else
    echo "content-manifest: tracked path missing: $f" >&2; exit 1
  fi
  printf '%s %s %s\n' "${h%% *}" "$t" "$f"
done
