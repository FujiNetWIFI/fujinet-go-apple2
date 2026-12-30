#!/usr/bin/env bash
# Build the signed release: the APK for GitHub and the bundle for Google Play.
# They have different keys: the APKs on GitHub have always had the debug key, and
# an update must have the same one.
set -euo pipefail
cd "$(dirname "$0")/.."
roms="${APPLE2_ROMS:?set APPLE2_ROMS to a directory with Apple II ROMs, to look for in the packages}"
check() {
    [[ -f "$1" ]] || { echo "not built: $1" >&2; exit 1; }
    if unzip -Z1 "$1" | grep -iE '\.rom$|keystore'; then
        echo "should not ship in $1" >&2; exit 1
    fi
    python3 tools/no_embedded_roms.py "$1" "$roms"
}
apk=app/build/outputs/apk/release/app-release.apk
aab=app/build/outputs/bundle/release/app-release.aab
tools/build.sh :app:testDebugUnitTest :app:assembleRelease -PgithubKey
check "$apk"
echo "GitHub: $apk"
[[ -f keystore.properties ]] || { echo "no bundle: keystore.properties missing (see docs/play-checklist.md)" >&2; exit 1; }
tools/build.sh :app:bundleRelease
check "$aab"
keytool -printcert -jarfile "$aab" | head -5
echo "Play:   $aab"
