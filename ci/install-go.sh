#!/usr/bin/env bash
# install-go.sh <goX.Y.Z> <sha256> <dest>: exact Go toolchain, hash-checked, fails on mismatch.
set -euo pipefail
v=$1; sum=$2; dest=$3
curl -fsSL --retry 3 -o /tmp/$v.tgz "https://go.dev/dl/$v.linux-amd64.tar.gz"
echo "$sum  /tmp/$v.tgz" | sha256sum -c -
mkdir -p "$dest" && tar -C "$dest" -xzf /tmp/$v.tgz
"$dest/go/bin/go" version
