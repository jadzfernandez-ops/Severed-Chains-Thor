#!/usr/bin/env bash
# Private release build: signed with our own key (android/release-signing.env, gitignored, never commit).
# Usage (Git Bash): bash android/tools/build-release.sh   ->   android/app/build/outputs/apk/release/app-release.apk
set -euo pipefail
cd "$(dirname "$0")/.."
set -a
. ./release-signing.env
set +a
export JAVA_HOME="${JAVA_HOME_21:-$(cygpath -m "$LOCALAPPDATA/Programs/jdk21/jdk-21.0.13.1+2")}"
GRADLE="$(ls -d ~/.gradle/wrapper/dists/gradle-8.13-all/*/gradle-8.13 | head -1)/bin/gradle"
"$GRADLE" --no-daemon :app:assembleRelease
