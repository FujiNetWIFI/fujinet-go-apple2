#!/usr/bin/env bash
#
# Stage the emulator cores the app compiles, into
# app/src/main/cpp-generated/apple2/:
#
#   core/        the session, the hosts and the controllers' logic, from
#                fujinet-go-apple2-desktop at DESKTOP_COMMIT
#   applewin/    AppleWin (][ to //e), and
#   kegs/        KEGS (the IIgs), each at the commit the desktop pins and with
#                the desktop's own edits to it
#   generated/   the ROM loader and the few resources it embeds
#
# with this app's patches (tools/core/patches/) applied. No Apple ROM is left
# in the staged tree: the loader reads the user's files at run time.
#
#   APPLE2_DESKTOP_SRC=/path    take that repository from a local checkout
#   APPLE2_APPLEWIN_SRC=/path   (still at the pinned commit, through git)
#   APPLE2_KEGS_SRC=/path
#   APPLE2_NO_PATCHES=/dir      leave the unpatched tree in /dir and stop
#                               (see export-patches.sh)
#
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
WORK="${SCRIPT_DIR}/work"
OUT="${REPO_ROOT}/app/src/main/cpp-generated/apple2"
PATCHES="${SCRIPT_DIR}/patches"

DESKTOP_URL="https://github.com/FujiNetWIFI/fujinet-go-apple2-desktop.git"
DESKTOP_COMMIT="9cf77bc"

fail() { echo "stage-core.sh: $*" >&2; exit 1; }

# provide NAME URL COMMIT LOCAL -> work/NAME.git holds COMMIT.
provide() {
    local name="$1" url="$2" commit="$3" local_src="${4:-}" git_dir="${WORK}/$1.git"
    if [[ ! -d "${git_dir}" ]]; then
        git init -q --bare "${git_dir}"
        git -C "${git_dir}" remote add origin "${url}"
        git -C "${git_dir}" config remote.origin.promisor true
        git -C "${git_dir}" config remote.origin.partialclonefilter blob:none
    fi
    git -C "${git_dir}" cat-file -e "${commit}^{commit}" 2>/dev/null && return
    if [[ -n "${local_src}" ]]; then
        git -C "${git_dir}" fetch -q "${local_src}" "+HEAD:refs/heads/local"
    elif [[ "${#commit}" -eq 40 ]]; then
        git -C "${git_dir}" fetch -q --depth 1 --filter=blob:none origin "${commit}"
    else
        git -C "${git_dir}" fetch -q --filter=blob:none origin "+refs/heads/main:refs/heads/main"
    fi
    git -C "${git_dir}" cat-file -e "${commit}^{commit}" 2>/dev/null \
        || fail "${name}: commit ${commit} is not in ${local_src:-${url}}"
}

mkdir -p "${WORK}"
provide desktop "${DESKTOP_URL}" "${DESKTOP_COMMIT}" "${APPLE2_DESKTOP_SRC:-}"
DESKTOP_GIT="${WORK}/desktop.git"
DESKTOP_SHA="$(git -C "${DESKTOP_GIT}" rev-parse "${DESKTOP_COMMIT}^{commit}")"
DEPS="$(git -C "${DESKTOP_GIT}" show "${DESKTOP_SHA}:cmake/Dependencies.cmake")"
dep() { sed -n "s/^set($1 \"\([^\"]*\)\").*/\1/p" <<<"${DEPS}"; }
DESKTOP_VERSION="$(git -C "${DESKTOP_GIT}" show "${DESKTOP_SHA}:CMakeLists.txt" \
    | tr '\n' ' ' | sed -n "s/.*project([^)]*VERSION \([0-9][0-9.]*\).*/\1/p")"
APPLEWIN_COMMIT="$(dep APPLEWIN_COMMIT)"
KEGS_COMMIT="$(dep KEGS_COMMIT)"
[[ "${#APPLEWIN_COMMIT}" -eq 40 && "${#KEGS_COMMIT}" -eq 40 ]] || fail "no pins in cmake/Dependencies.cmake"
FW_COMMIT="$(sed -n 's/^FUJINET_COMMIT="\([0-9a-f]*\)".*/\1/p' "${REPO_ROOT}/tools/fujinet/build-fujinet.sh")"
[[ "${FW_COMMIT}" == "$(dep FUJINET_COMMIT)" ]] \
    || echo "stage-core.sh: note: the firmware pin (${FW_COMMIT:-none}) is not the desktop's ($(dep FUJINET_COMMIT))" >&2

shopt -s nullglob
patches=("${PATCHES}"/*.patch)
script_hash="$(cat "${BASH_SOURCE[0]}" "${patches[@]}" | sha256sum | cut -c1-16)"
want="desktop_commit=${DESKTOP_SHA}
desktop_version=${DESKTOP_VERSION}
applewin_commit=${APPLEWIN_COMMIT}
kegs_commit=${KEGS_COMMIT}
script=${script_hash}"
if [[ -z "${APPLE2_NO_PATCHES:-}" && -f "${OUT}/.source-info" && "$(cat "${OUT}/.source-info")" == "${want}" ]]; then
    exit 0
fi
provide applewin "$(dep APPLEWIN_URL)" "${APPLEWIN_COMMIT}" "${APPLE2_APPLEWIN_SRC:-}"
provide kegs "$(dep KEGS_URL)" "${KEGS_COMMIT}" "${APPLE2_KEGS_SRC:-}"

TMP="${WORK}/tree"
rm -rf "${TMP}"
mkdir -p "${TMP}/applewin" "${TMP}/kegs" "${TMP}/generated" "${WORK}/kegs-src"
git -C "${DESKTOP_GIT}" archive "${DESKTOP_SHA}" core tools/applewin tools/iigs | tar -x -C "${TMP}"
git -C "${WORK}/applewin.git" archive "${APPLEWIN_COMMIT}" source resource libyaml minizip \
    | tar -x -C "${TMP}/applewin"
git -C "${WORK}/kegs.git" archive "${KEGS_COMMIT}" upstream/kegs/src | tar -x -C "${WORK}/kegs-src"
cp "${WORK}/kegs-src/upstream/kegs/src/"*.{c,h} "${TMP}/kegs/"
rm -rf "${WORK}/kegs-src"
python3 -I "${TMP}/tools/applewin/patch-staged-tree.py" "${TMP}/applewin" > "${WORK}/patch-applewin.log"
python3 -I "${TMP}/tools/iigs/patch-staged-kegs.py" "${TMP}/kegs" > "${WORK}/patch-kegs.log"
rm -rf "${TMP}/core/tests" "${TMP}/core/iigs/roms" "${TMP}/core/src/audio_sdl.c" \
    "${TMP}/core/src"/help* "${TMP}/core/include/apple2help.h"

if [[ -n "${APPLE2_NO_PATCHES:-}" ]]; then
    mkdir -p "${APPLE2_NO_PATCHES}"
    rsync -a --delete --exclude=.git "${TMP}/" "${APPLE2_NO_PATCHES}/"
    exit 0
fi
for p in "${patches[@]}"; do
    patch -s -p1 --fuzz=0 --no-backup-if-mismatch -d "${TMP}" < "${p}" || fail "$(basename "${p}") does not apply"
done

python3 -I "${TMP}/tools/applewin/generate-rom-loader.py" "${TMP}/applewin/resource/CMakeLists.txt" \
    "${TMP}/generated/apple2roms_loader.cpp" "${TMP}/generated/apple2roms_data.h" "${WORK}/embedded.txt"
while IFS= read -r f; do
    [[ -n "${f}" ]] || continue
    python3 -I "${TMP}/tools/applewin/xxd-i.py" "${TMP}/applewin/resource/${f}" "${TMP}/generated/${f}.cpp"
done < "${WORK}/embedded.txt"
find "${TMP}/applewin/resource" -type f ! -name '*.h' -delete
[[ -z "$(find "${TMP}" -iname '*.rom')" ]] || fail "a ROM image is left in the staged tree"
rm -rf "${TMP}/tools"

printf "%s\n" "${want}" > "${TMP}/.source-info"
# rsync keeps the times of unchanged files, so a re-stage rebuilds only what moved.
mkdir -p "${OUT}"
rsync -a --checksum --no-times --delete "${TMP}/" "${OUT}/"
rm -rf "${TMP}"
echo "core staged: desktop ${DESKTOP_VERSION} (${DESKTOP_SHA:0:9}), AppleWin ${APPLEWIN_COMMIT:0:9}, KEGS ${KEGS_COMMIT:0:9}"
