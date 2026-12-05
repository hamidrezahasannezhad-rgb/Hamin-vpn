#!/usr/bin/env bash
# install-jdk.sh: exact Temurin JDK 21 build, hash-checked.
set -euo pipefail
source "$(dirname "$0")/pins.env"
curl -fsSL --retry 3 -o /tmp/jdk.tgz "$JDK_URL"
echo "$JDK_SHA256  /tmp/jdk.tgz" | sha256sum -c -
mkdir -p "$RUNNER_TEMP/jdk" && tar -C "$RUNNER_TEMP/jdk" --strip-components=1 -xzf /tmp/jdk.tgz
echo "JAVA_HOME=$RUNNER_TEMP/jdk" >> "$GITHUB_ENV"
echo "$RUNNER_TEMP/jdk/bin" >> "$GITHUB_PATH"
"$RUNNER_TEMP/jdk/bin/java" -version
