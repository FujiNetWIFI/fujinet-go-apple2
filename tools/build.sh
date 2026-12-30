#!/usr/bin/env bash
# gradlew with the pinned NDK: some systems export ANDROID_NDK* for another one
# (Arch does), and it wins over ndkVersion in parts of the build.
#   tools/build.sh -Pabi=x86_64 :app:assembleDebug
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
sdk="$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null || true)"
sdk="${sdk:-${ANDROID_HOME:?no sdk.dir in local.properties and no ANDROID_HOME}}"
ndk="${sdk}/ndk/$(sed -n 's/^NDK_VERSION="\([^"]*\)".*/\1/p' tools/fujinet/build-fujinet.sh)"
export ANDROID_NDK="${ndk}" ANDROID_NDK_HOME="${ndk}" ANDROID_NDK_ROOT="${ndk}"
exec ./gradlew "$@"
