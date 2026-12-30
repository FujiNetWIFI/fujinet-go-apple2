#!/usr/bin/env bash
# Writes the patches from an edited git copy of the staged tree (one commit
# "base", the edits uncommitted):
#   APPLE2_NO_PATCHES=/path/to/tree tools/core/stage-core.sh
#   tools/core/export-patches.sh /path/to/tree
set -euo pipefail
out="$(cd "$(dirname "$0")" && pwd)/patches"
cd "$1"
git add -AN
covered=()
one() { local f="$1"; shift; covered+=("$@"); git diff --no-color --src-prefix=a/ --dst-prefix=b/ -- "$@" | sed "/^index /d" > "${out}/${f}"; }
one 0001-imported-roms.patch tools/applewin/generate-rom-loader.py core/src/machine.c \
  applewin/source/linux applewin/source/frontends/common2
one 0002-platform-audio-and-pacing.patch core/src/platform.h core/applewin core/iigs/iigs_host.c core/src/session.c \
  core/src/session_internal.h core/include/apple2session.h
one 0003-fujinet-runtime.patch core/src/fujinet_runtime.c
one 0004-android-build.patch applewin/source/CMakeLists.txt applewin/libyaml applewin/minizip kegs
one 0005-keyboard.patch core/src/apple2_keyboard.c
left="$(git diff --name-only -- . $(printf ' :!%s' "${covered[@]}"))"
[[ -z "${left}" ]] || { echo "edited, but in no patch: ${left}" >&2; exit 1; }
find "${out}" -size 0 -delete
