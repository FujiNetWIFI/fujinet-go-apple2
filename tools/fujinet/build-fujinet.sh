#!/usr/bin/env bash
#
# Build the FujiNet runtime for the Android app: libfujinet.so for each ABI,
# plus its runtime assets (fnconfig.ini, data, SD).
#
# The firmware is a clone of its own, made here and pinned to the commit that the
# desktop app pins (tools/core/stage-core.sh compares the two). FUJINET_SRC=/path
# builds a working checkout instead.
#
# The target is APPLE, the desktop's too: it dials the emulator's SmartPort card
# (SmartPort over SLIP) on 127.0.0.1:1985, and the web admin UI is on
# 127.0.0.1:64001.
#
# The staged copy is adapted for a library that lives in the app's process (a
# shared library with an entry wrapper, no exit(), absolute data paths, bionic
# fixes) by text transforms; a transform whose anchor is gone stops the build.
#
# Every ABI has its own staged tree under work/, so they build side by side.
#   FN_JOBS=n         compiler jobs for each ABI (default 8)
#   FN_PATCH_ONLY=1   stage and patch, but do not build

set -euo pipefail

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" &>/dev/null && pwd)
PROJECT_ROOT=$(cd -- "${SCRIPT_DIR}/../.." &>/dev/null && pwd)
SUPPORT_DIR="${SCRIPT_DIR}/support"
WORK_ROOT="${SCRIPT_DIR}/work"
CLONE_DIR=""   # work/stage-<abi>, set for each ABI
GENERATED_ASSET_ROOT="${PROJECT_ROOT}/app/src/main/assets-generated/fujinet"
GENERATED_JNI_ROOT="${PROJECT_ROOT}/app/src/main/jniLibs-generated"

FUJINET_URL="https://github.com/FujiNetWIFI/fujinet-firmware.git"
FUJINET_COMMIT="a60742cafd06fe3b90ac100dbafc1c032f644ee1"
FUJINET_PINNED_DIR="${WORK_ROOT}/firmware"
FUJINET_SRC="${FUJINET_SRC:-}"
NDK_VERSION="29.0.14206865"   # as in app/build.gradle.kts
PC_TARGET="APPLE"
SLIP_PORT=1985

MBEDTLS_URL="https://github.com/Mbed-TLS/mbedtls.git"
MBEDTLS_TAG="mbedtls-3.6.5"
MBEDTLS_COMMIT="e185d7fd85499c8ce5ca2a54f5cf8fe7dbe3f8df"
MBEDTLS_SOURCE_DIR="${WORK_ROOT}/mbedtls-src"
MBEDTLS_BUILD_ROOT="${WORK_ROOT}/mbedtls-build"
MBEDTLS_INSTALL_ROOT="${WORK_ROOT}/mbedtls-install"
# x86 (32-bit) excluded, matching the packaged ABIs (see app/build.gradle.kts).
DEFAULT_ANDROID_ABIS=("armeabi-v7a" "arm64-v8a" "x86_64")

REQUESTED_ABIS=()
BUILD_ALL_ABIS=0
REFRESH_CLONE=0
ANDROID_ABI_VALUE=""

usage() {
    cat <<'EOF'
Usage: bash tools/fujinet/build-fujinet.sh (--all-abis | --abi <abi> [--abi <abi> ...]) [--refresh]

Builds the FujiNet runtime for the Android app from the pinned fujinet-firmware.
EOF
}

fail() {
    echo "build-fujinet.sh: $*" >&2
    exit 1
}

abi_supported() {
    local abi="$1" candidate
    for candidate in "${DEFAULT_ANDROID_ABIS[@]}"; do
        [[ "${candidate}" == "${abi}" ]] && return 0
    done
    return 1
}

resolve_requested_abis() {
    local -a resolved=()
    local abi
    if [[ "${BUILD_ALL_ABIS}" -eq 1 ]]; then
        printf '%s\n' "${DEFAULT_ANDROID_ABIS[@]}"
        return
    fi
    [[ "${#REQUESTED_ABIS[@]}" -gt 0 ]] || fail "Specify --all-abis or at least one --abi"
    for abi in "${REQUESTED_ABIS[@]}"; do
        abi_supported "${abi}" || fail "Unsupported ABI: ${abi}"
        if [[ " ${resolved[*]} " != *" ${abi} "* ]]; then
            resolved+=("${abi}")
        fi
    done
    printf '%s\n' "${resolved[@]}"
}

read_sdk_dir() {
    if [[ -n "${ANDROID_SDK_ROOT:-}" ]]; then
        printf '%s\n' "${ANDROID_SDK_ROOT}"
        return
    fi
    local local_properties="${PROJECT_ROOT}/local.properties"
    if [[ -f "${local_properties}" ]]; then
        local sdk_dir
        sdk_dir=$(sed -n 's/^sdk.dir=//p' "${local_properties}" | tail -n 1)
        [[ -n "${sdk_dir}" ]] && { printf '%s\n' "${sdk_dir}"; return; }
    fi
    fail "ANDROID_SDK_ROOT is not set and sdk.dir is missing from local.properties"
}

# The pinned NDK from the SDK. The ANDROID_NDK* variables are not used: on Arch
# they name /opt/android-ndk, which follows the distribution's latest release.
resolve_ndk_dir() {
    local ndk_dir="${FN_NDK_DIR:-$(read_sdk_dir)/ndk/${NDK_VERSION}}"
    [[ -f "${ndk_dir}/build/cmake/android.toolchain.cmake" ]] || fail \
        "NDK ${NDK_VERSION} not found at ${ndk_dir} (sdkmanager 'ndk;${NDK_VERSION}')"
    printf '%s\n' "${ndk_dir}"
}

provide_firmware() {
    if [[ -n "${FUJINET_SRC}" ]]; then
        [[ -f "${FUJINET_SRC}/build.sh" ]] || fail "no fujinet-firmware at FUJINET_SRC=${FUJINET_SRC}"
        return
    fi
    FUJINET_SRC="${FUJINET_PINNED_DIR}"
    if [[ ! -d "${FUJINET_SRC}/.git" ]]; then
        git clone --filter=blob:none --no-checkout "${FUJINET_URL}" "${FUJINET_SRC}"
    fi
    if [[ "$(git -C "${FUJINET_SRC}" rev-parse HEAD)" != "${FUJINET_COMMIT}" \
          || ! -f "${FUJINET_SRC}/build.sh" ]]; then
        git -C "${FUJINET_SRC}" cat-file -e "${FUJINET_COMMIT}^{commit}" 2>/dev/null \
            || git -C "${FUJINET_SRC}" fetch --filter=blob:none origin "${FUJINET_COMMIT}"
        git -C "${FUJINET_SRC}" -c advice.detachedHead=false checkout "${FUJINET_COMMIT}"
    fi
}

# The staged copy has no .git; without this, git would describe the app's own
# repository around it.
export_firmware_version() {
    FUJINET_BUILD_DESCRIBE="$(git -C "${FUJINET_SRC}" describe --always HEAD 2>/dev/null || true)"
    FUJINET_BUILD_SHA="$(git -C "${FUJINET_SRC}" rev-parse HEAD 2>/dev/null || true)"
    FUJINET_BUILD_DIRTY=0
    [[ -z "$(git -C "${FUJINET_SRC}" status --porcelain 2>/dev/null)" ]] || FUJINET_BUILD_DIRTY=1
    export FUJINET_BUILD_DESCRIBE FUJINET_BUILD_SHA FUJINET_BUILD_DIRTY
}

stage_local_source() {
    rm -rf "${CLONE_DIR}"
    mkdir -p "${WORK_ROOT}"
    rsync -a --delete \
        --exclude '.git' --exclude 'build/' --exclude 'dist/' \
        "${FUJINET_SRC}/" "${CLONE_DIR}/"
}

apply_android_patches() {
    python3 - "${CLONE_DIR}" "${SUPPORT_DIR}" <<'PY'
from pathlib import Path
import sys

clone_dir = Path(sys.argv[1])
support_dir = Path(sys.argv[2])

def patch(rel, transforms, required=True):
    p = clone_dir / rel
    if not p.exists():
        if required:
            sys.exit(f"build-fujinet.sh: expected file missing: {rel}")
        return
    text = p.read_text()
    for old, new, *opt in transforms:
        count = opt[0] if opt else 1
        if old not in text:
            if new in text:
                continue
            sys.exit(f"build-fujinet.sh: patch anchor not found in {rel}:\n---\n{old[:200]}\n---")
        text = text.replace(old, new, count)
    p.write_text(text)

# --- build.sh: Android cross-compile wiring -------------------------------
patch("build.sh", [
    (
        '  export PROJECT_CONFIG=$INI_FILE\n  GEN_CMD=""\n',
        '  export PROJECT_CONFIG=$INI_FILE\n'
        '  CMAKE_EXTRA_ARGS=()\n'
        '  if [ -n "${ANDROID_NDK_HOME}" ] ; then\n'
        '    if [ -z "${ANDROID_ABI}" ] ; then\n'
        '      echo "ANDROID_ABI must be set for Android PC builds"\n'
        '      exit 1\n'
        '    fi\n'
        '    ANDROID_PLATFORM=${ANDROID_PLATFORM:-android-26}\n'
        '    CMAKE_EXTRA_ARGS+=(\n'
        '      "-DCMAKE_TOOLCHAIN_FILE=${ANDROID_NDK_HOME}/build/cmake/android.toolchain.cmake"\n'
        '      "-DANDROID_ABI=${ANDROID_ABI}"\n'
        '      "-DANDROID_PLATFORM=${ANDROID_PLATFORM}"\n'
        '      "-DANDROID_STL=c++_static"\n'
        '      "-DFUJINET_ANDROID=ON"\n'
        '      "-DCMAKE_POLICY_VERSION_MINIMUM=3.5"\n'
        '      "-DWITH_MBEDTLS=ON"\n'
        '      "-DWITH_GSSAPI=OFF"\n'
        '      "-DWITH_EXAMPLES=OFF"\n'
        '    )\n'
        '    if [ -n "${MBEDTLS_ROOT_DIR}" ] ; then\n'
        '      CMAKE_EXTRA_ARGS+=("-DMBEDTLS_ROOT_DIR=${MBEDTLS_ROOT_DIR}")\n'
        '    fi\n'
        '  fi\n'
        '  GEN_CMD=""\n',
    ),
    (
        '    cmake .. -DCMAKE_EXPORT_COMPILE_COMMANDS=1 -DFUJINET_TARGET=$PC_TARGET "$@"\n',
        '    cmake .. "${CMAKE_EXTRA_ARGS[@]}" -DCMAKE_EXPORT_COMPILE_COMMANDS=1 -DFUJINET_TARGET=$PC_TARGET "$@"\n',
    ),
    (
        '    cmake "$GEN_CMD" .. -DCMAKE_EXPORT_COMPILE_COMMANDS=1 -DFUJINET_TARGET=$PC_TARGET "$@"\n',
        '    cmake "$GEN_CMD" .. "${CMAKE_EXTRA_ARGS[@]}" -DCMAKE_EXPORT_COMPILE_COMMANDS=1 -DFUJINET_TARGET=$PC_TARGET "$@"\n',
    ),
    (
        '    cmake .. -DFUJINET_TARGET=$PC_TARGET -DCMAKE_BUILD_TYPE=$BUILD_TYPE "$@"\n',
        '    cmake .. "${CMAKE_EXTRA_ARGS[@]}" -DFUJINET_TARGET=$PC_TARGET -DCMAKE_BUILD_TYPE=$BUILD_TYPE "$@"\n',
    ),
    (
        '    cmake "$GEN_CMD" .. -DFUJINET_TARGET=$PC_TARGET -DCMAKE_BUILD_TYPE=$BUILD_TYPE "$@"\n',
        '    cmake "$GEN_CMD" .. "${CMAKE_EXTRA_ARGS[@]}" -DFUJINET_TARGET=$PC_TARGET -DCMAKE_BUILD_TYPE=$BUILD_TYPE "$@"\n',
    ),
    (
        # PC_BUILD is never set in build.sh; a PC build does not need PlatformIO
        'if [ -z "${PC_BUILD}" ] ; then\n',
        'if [ -z "${PC_TARGET}" ] ; then\n',
    ),
    (
        # let the host's pyyaml and jinja2 satisfy the prerequisite check
        '        ${PYTHON} -m venv "${VENV_ROOT}" || exit 1\n',
        '        ${PYTHON} -m venv --system-site-packages "${VENV_ROOT}" || exit 1\n',
    ),
])

# --- fujinet_pc.cmake: SHARED target, mbedTLS, expat, dist ----------------
patch("CMakeLists.txt", [
    (
        '    enable_testing()\n'
        '    add_subdirectory(tests)\n',
        '    if(NOT FUJINET_ANDROID)\n'
        '        enable_testing()\n'
        '        add_subdirectory(tests)\n'
        '    endif()\n',
    ),
])
patch("fujinet_pc.cmake", [
    (
        # NDK clang warns that libssh's -fstack-clash-protection is unused on
        # armeabi-v7a, which -Werror turns into a failure.
        'add_compile_options(-Werror)\n',
        'if(NOT FUJINET_ANDROID)\n'
        '    add_compile_options(-Werror)\n'
        'endif()\n',
    ),
    (
        'add_executable(fujinet ${SOURCES})\n',
        'if(FUJINET_ANDROID)\n'
        '    add_library(fujinet SHARED ${SOURCES} android/fujinet_android_entry.cpp)\n'
        '    set_target_properties(fujinet PROPERTIES OUTPUT_NAME "fujinet")\n'
        '    target_compile_definitions(fujinet PRIVATE FUJINET_ANDROID=1)\n'
        'else()\n'
        '    add_executable(fujinet ${SOURCES})\n'
        'endif()\n',
    ),
    (
        'target_link_libraries(fujinet pthread expat cjson cjson_utils smb2 ssh nfs gumbo_fn)\n',
        'if(FUJINET_ANDROID)\n'
        '    set(ENABLE_PROGRAMS OFF CACHE BOOL "" FORCE)\n'
        '    set(ENABLE_TESTING OFF CACHE BOOL "" FORCE)\n'
        '    add_subdirectory(components/expat/expat/expat)\n'
        '    find_library(ANDROID_LOG_LIB log)\n'
        '    target_link_libraries(fujinet expat cjson cjson_utils smb2 ssh nfs gumbo_fn ${ANDROID_LOG_LIB})\n'
        'else()\n'
        '    target_link_libraries(fujinet pthread expat cjson cjson_utils smb2 ssh nfs gumbo_fn)\n'
        'endif()\n',
    ),
    (
        '        COMMAND ${CMAKE_COMMAND} -E copy $<TARGET_FILE:fujinet> dist\n',
        '        COMMAND ${CMAKE_COMMAND} -E copy $<TARGET_FILE:fujinet> dist/libfujinet.so\n',
        2,
    ),
])

# --- fnSystem: clear_shutdown_request() + Android reboot guard ------------
patch("lib/hardware/fnSystem.h", [
    (
        '    int request_for_shutdown();\n'
        '    int check_for_shutdown();\n',
        '    int request_for_shutdown();\n'
        '    int check_for_shutdown();\n'
        '    void clear_shutdown_request();\n',
    ),
])
patch("lib/hardware/fnSystem.cpp", [
    (
        'int SystemManager::check_for_shutdown()\n'
        '{\n'
        '    return _shutdown_requests;\n'
        '}\n',
        'int SystemManager::check_for_shutdown()\n'
        '{\n'
        '    return _shutdown_requests;\n'
        '}\n'
        'void SystemManager::clear_shutdown_request()\n'
        '{\n'
        '    _shutdown_requests = 0;\n'
        # the web page's Restart sets this timer; the next run is in the same
        # process and would find it long past, and restart for ever
        '    _reboot_at = 0;\n'
        '}\n',
    ),
    (
        '        // do cleanup and exit\n'
        '        Debug_println("SystemManager::reboot - exiting ...");\n'
        '        // FN will be restarted if ended with EXIT_AND_RESTART (75)\n'
        '        exit(_reboot_code);\n',
        '        // do cleanup and exit\n'
        '        Debug_println("SystemManager::reboot - exiting ...");\n'
        '#if defined(FUJINET_ANDROID)\n'
        '        // Android embeds FujiNet in-process; exit() would kill the app.\n'
        '        // Ask the service loop to stop so the app can restart the thread.\n'
        '        request_for_shutdown();\n'
        '        return;\n'
        '#else\n'
        '        // FN will be restarted if ended with EXIT_AND_RESTART (75)\n'
        '        exit(_reboot_code);\n'
        '#endif\n',
    ),
])

# --- libssh FindMbedTLS.cmake: use explicit Android static-lib paths ------
patch("components_pc/libssh/cmake/Modules/FindMbedTLS.cmake", [
    (
        'find_path(MBEDTLS_INCLUDE_DIR\n',
        '# [fujinet-go-apple2] Resolve the cross-compiled Android mbedTLS directly;\n'
        '# CMake find_library/find_path are sysroot-restricted under the NDK.\n'
        'if(DEFINED MBEDTLS_ROOT_DIR AND EXISTS "${MBEDTLS_ROOT_DIR}/include/mbedtls/ssl.h")\n'
        '    set(MBEDTLS_INCLUDE_DIR "${MBEDTLS_ROOT_DIR}/include" CACHE PATH "" FORCE)\n'
        '    set(MBEDTLS_SSL_LIBRARY "${MBEDTLS_ROOT_DIR}/lib/libmbedtls.a" CACHE FILEPATH "" FORCE)\n'
        '    set(MBEDTLS_CRYPTO_LIBRARY "${MBEDTLS_ROOT_DIR}/lib/libmbedcrypto.a" CACHE FILEPATH "" FORCE)\n'
        '    set(MBEDTLS_X509_LIBRARY "${MBEDTLS_ROOT_DIR}/lib/libmbedx509.a" CACHE FILEPATH "" FORCE)\n'
        'endif()\n'
        'find_path(MBEDTLS_INCLUDE_DIR\n',
    ),
])

# --- linux_termios2.h: bionic already defines struct termios2 -------------
patch("lib/compat/linux_termios2.h", [
    (
        'struct termios2 {\n'
        '        tcflag_t c_iflag;               /* input mode flags */\n'
        '        tcflag_t c_oflag;               /* output mode flags */\n'
        '        tcflag_t c_cflag;               /* control mode flags */\n'
        '        tcflag_t c_lflag;               /* local mode flags */\n'
        '        cc_t c_line;                    /* line discipline */\n'
        '        cc_t c_cc[LINUX_NCCS];          /* control characters */\n'
        '        speed_t c_ispeed;               /* input speed */\n'
        '        speed_t c_ospeed;               /* output speed */\n'
        '};\n',
        '#ifndef __ANDROID__\n'
        'struct termios2 {\n'
        '        tcflag_t c_iflag;               /* input mode flags */\n'
        '        tcflag_t c_oflag;               /* output mode flags */\n'
        '        tcflag_t c_cflag;               /* control mode flags */\n'
        '        tcflag_t c_lflag;               /* local mode flags */\n'
        '        cc_t c_line;                    /* line discipline */\n'
        '        cc_t c_cc[LINUX_NCCS];          /* control characters */\n'
        '        speed_t c_ispeed;               /* input speed */\n'
        '        speed_t c_ospeed;               /* output speed */\n'
        '};\n'
        '#endif\n',
    ),
], required=False)

# --- libssh misc.c: S_IWRITE not defined on Android ----------------------
patch("components_pc/libssh/src/misc.c", [
    (
        '#include <sys/stat.h>\n'
        '#include <sys/types.h>\n',
        '#include <sys/stat.h>\n'
        '#include <sys/types.h>\n'
        '#ifndef S_IWRITE\n'
        '#define S_IWRITE S_IWUSR\n'
        '#endif\n',
    ),
], required=False)

# --- fnFsSPIFFS: absolute flash "data" root (Android in-process) -----------
patch("lib/FileSystem/fnFsSPIFFS.cpp", [
    (
        '    strlcpy(_basepath, "data", sizeof(_basepath));',
        '    {\n'
        '        const char *fn_root = getenv("FUJINET_RUNTIME_ROOT");\n'
        '        if (fn_root && *fn_root) {\n'
        '            strlcpy(_basepath, fn_root, sizeof(_basepath));\n'
        '            strlcat(_basepath, "/data", sizeof(_basepath));\n'
        '        } else {\n'
        '            strlcpy(_basepath, "data", sizeof(_basepath));\n'
        '        }\n'
        '    }',
    ),
])

# --- mgHttpClient: absolute CA bundle path (Android in-process) ------------
# A second start would put another modem and printer on the front of the SmartPort
# chain, and the first disk would no longer be unit 1, from where GS/OS boots.
patch("src/main.cpp", [
    (
        '    iwmModem *sioR;\n',
        '    static iwmModem *sioR = nullptr;\n',
    ),
    (
        '    sioR = new iwmModem(ptrfs, Config.get_modem_sniffer_enabled());\n',
        '    if (!sioR) sioR = new iwmModem(ptrfs, Config.get_modem_sniffer_enabled());\n',
    ),
    (
        '    iwmPrinter *ptr = new iwmPrinter(ptrfs, ptype);\n',
        '    static iwmPrinter *ptr = nullptr;\n'
        '    if (!ptr) ptr = new iwmPrinter(ptrfs, ptype);\n'
        '    else ptr->set_printer_type(ptype);\n',
    ),
])

patch("lib/http/mgHttpClient.cpp", [
    (
        '        tempCa = mg_file_read(&mg_fs_posix, "data/ca.pem");',
        '        const char *fn_root = getenv("FUJINET_RUNTIME_ROOT");\n'
        '        std::string ca_path = (fn_root && *fn_root)\n'
        '            ? std::string(fn_root) + "/data/ca.pem"\n'
        '            : std::string("data/ca.pem");\n'
        '        tempCa = mg_file_read(&mg_fs_posix, ca_path.c_str());',
    ),
])

# --- version_common.py: work without git, and take the version from the
# --- environment (export_firmware_version) ------------------------------------
patch("version_common.py", [
    (
        'import re\n'
        'import subprocess\n',
        'import os\n'
        'import re\n'
        'import subprocess\n',
    ),
    (
        'def run_command(cmd):\n'
        '  return subprocess.check_output(cmd, universal_newlines=True).strip()\n',
        'def run_command(cmd):\n'
        '  return subprocess.check_output(cmd, universal_newlines=True).strip()\n'
        '\n'
        'def _try_command(cmd, default=""):\n'
        '  """git-optional variant: the Android build\n'
        '  compiles a staged copy of this tree that has no git metadata."""\n'
        '  try:\n'
        '    return run_command(cmd)\n'
        '  except (FileNotFoundError, subprocess.CalledProcessError):\n'
        '    return default\n',
    ),
    (
        '  files = run_command(["git", "diff", "--name-only"]).split("\\n")\n',
        '  # Without .git here, plain git would answer for whatever repository\n'
        '  # encloses the staged tree; the caller reports the real state.\n'
        '  dirty = os.environ.get("FUJINET_BUILD_DIRTY")\n'
        '  if dirty is not None:\n'
        '    return ["(source checkout)"] if dirty == "1" else []\n'
        '  files = _try_command(["git", "diff", "--name-only"]).split("\\n")\n',
    ),
    (
        '  """raw output of `git describe --always HEAD`"""\n'
        '  return run_command(["git", "describe", "--always", "HEAD"])\n',
        '  """raw output of `git describe --always HEAD`"""\n'
        '  env = os.environ.get("FUJINET_BUILD_DESCRIBE")\n'
        '  if env:\n'
        '    return env\n'
        '  # "0000000" parses as the no-reachable-tag case rather than\n'
        '  # dropping an unparsable string into the version string.\n'
        '  return _try_command(["git", "describe", "--always", "HEAD"],\n'
        '                      "0000000")\n',
    ),
    (
        'def get_commit_sha(short=False):\n'
        '  cmd = ["git", "rev-parse", "HEAD"]\n',
        'def get_commit_sha(short=False):\n'
        '  env = os.environ.get("FUJINET_BUILD_SHA")\n'
        '  if env:\n'
        '    return env[:7] if short else env\n'
        '  cmd = ["git", "rev-parse", "HEAD"]\n',
    ),
])


# --- Drop in the Android entry-point wrapper ------------------------------
android_dir = clone_dir / "android"
android_dir.mkdir(exist_ok=True)
(android_dir / "fujinet_android_entry.cpp").write_text(
    (support_dir / "fujinet_android_entry.cpp").read_text()
)
PY
}

apply_local_patch_files() {
    local patch_dir="${SCRIPT_DIR}/patches"
    [[ -d "${patch_dir}" ]] || return 0
    local patch_file
    while IFS= read -r patch_file; do
        patch -d "${CLONE_DIR}" -p1 < "${patch_file}"
    done < <(find "${patch_dir}" -maxdepth 1 -type f -name '*.patch' | sort)
}

configure_mbedtls_for_android() {
    python3 - "${MBEDTLS_SOURCE_DIR}/include/mbedtls/mbedtls_config.h" <<'PY'
from pathlib import Path
import sys
config_h = Path(sys.argv[1])
text = config_h.read_text()
for old, new in (
    ('//#define MBEDTLS_THREADING_C\n', '#define MBEDTLS_THREADING_C\n'),
    ('//#define MBEDTLS_THREADING_PTHREAD\n', '#define MBEDTLS_THREADING_PTHREAD\n'),
):
    if old in text:
        text = text.replace(old, new)
config_h.write_text(text)
PY
}

prepare_mbedtls_source() {
    if [[ "${REFRESH_CLONE}" -eq 1 ]]; then
        rm -rf "${MBEDTLS_SOURCE_DIR}"
    fi
    if [[ ! -d "${MBEDTLS_SOURCE_DIR}/.git" ]]; then
        rm -rf "${MBEDTLS_SOURCE_DIR}"
        mkdir -p "${WORK_ROOT}"
        git clone --depth 1 --branch "${MBEDTLS_TAG}" "${MBEDTLS_URL}" "${MBEDTLS_SOURCE_DIR}"
    fi
    (
        cd "${MBEDTLS_SOURCE_DIR}"
        git fetch --depth 1 origin "${MBEDTLS_COMMIT}"
        git checkout --detach "${MBEDTLS_COMMIT}"
        git submodule update --init --recursive --depth 1
    )
}

build_mbedtls() {
    local mbedtls_build_dir="${MBEDTLS_BUILD_ROOT}/${ANDROID_ABI_VALUE}"
    local mbedtls_install_dir="${MBEDTLS_INSTALL_ROOT}/${ANDROID_ABI_VALUE}"

    if [[ "${REFRESH_CLONE}" -eq 0 ]] \
        && [[ -f "${mbedtls_install_dir}/lib/libmbedtls.a" ]] \
        && [[ -f "${mbedtls_install_dir}/lib/libmbedx509.a" ]] \
        && [[ -f "${mbedtls_install_dir}/lib/libmbedcrypto.a" ]]; then
        export MBEDTLS_ROOT_DIR="${mbedtls_install_dir}"
        return
    fi

    rm -rf "${mbedtls_build_dir}" "${mbedtls_install_dir}"
    mkdir -p "${MBEDTLS_BUILD_ROOT}" "${MBEDTLS_INSTALL_ROOT}"

    cmake \
        -S "${MBEDTLS_SOURCE_DIR}" \
        -B "${mbedtls_build_dir}" \
        -DCMAKE_TOOLCHAIN_FILE="${TOOLCHAIN_FILE}" \
        -DANDROID_ABI="${ANDROID_ABI_VALUE}" \
        -DANDROID_PLATFORM="${ANDROID_PLATFORM:-android-26}" \
        -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_INSTALL_PREFIX="${mbedtls_install_dir}" \
        -DCMAKE_INSTALL_LIBDIR=lib \
        -DENABLE_PROGRAMS=OFF \
        -DENABLE_TESTING=OFF \
        -DMBEDTLS_FATAL_WARNINGS=OFF \
        -DUSE_STATIC_MBEDTLS_LIBRARY=ON \
        -DUSE_SHARED_MBEDTLS_LIBRARY=OFF \
        -DLINK_WITH_PTHREAD=ON \
        -DDISABLE_PACKAGE_CONFIG_AND_INSTALL=OFF

    cmake --build "${mbedtls_build_dir}" --target install
    [[ -f "${mbedtls_install_dir}/lib/libmbedtls.a" ]] || fail "Expected libmbedtls.a under ${mbedtls_install_dir}/lib"
    export MBEDTLS_ROOT_DIR="${mbedtls_install_dir}"
}

force_boip_config() {
    # The APPLE target keeps the address it dials in the [BOIP] section.
    python3 - "${GENERATED_ASSET_ROOT}/fnconfig.ini" "${SLIP_PORT}" <<'PY'
from pathlib import Path
import sys, re
ini = Path(sys.argv[1])
port = sys.argv[2]
text = ini.read_text() if ini.exists() else ""
section = f"[BOIP]\nenabled=1\nhost=127.0.0.1\nport={port}\n"
if re.search(r'(?im)^\[BOIP\]', text):
    text = re.sub(r'(?ims)^\[BOIP\].*?(?=^\[|\Z)', section, text)
else:
    if text and not text.endswith("\n"):
        text += "\n"
    text += "\n" + section
ini.write_text(text)
PY
}

copy_shared_outputs() {
    local dist_dir="$1"
    [[ -d "${dist_dir}/data" ]] || fail "Expected FujiNet data directory at ${dist_dir}/data"
    [[ -d "${dist_dir}/SD" ]] || fail "Expected FujiNet SD directory at ${dist_dir}/SD"
    [[ -f "${dist_dir}/fnconfig.ini" ]] || fail "Expected FujiNet config at ${dist_dir}/fnconfig.ini"

    mkdir -p "${GENERATED_ASSET_ROOT}"
    cp -R "${dist_dir}/data" "${GENERATED_ASSET_ROOT}/data"
    cp -R "${dist_dir}/SD" "${GENERATED_ASSET_ROOT}/SD"
    # Prefer the firmware's own per-target default config over the generic
    # one the PC build drops in dist/. The generic file is Atari-flavoured
    # (hsioindex, [Cassette], enable_apetime/enable_pclink, and a host list of
    # Atari community TNFS servers) and nothing in the build selects the
    # per-target file for a PC target, so without this the app boots into
    # CONFIG showing Atari hosts.
    local target_cfg="${CLONE_DIR}/data/webui/device_specific/BUILD_${PC_TARGET}/fnconfig.ini"
    if [[ -f "${target_cfg}" ]]; then
        echo "Using the firmware's BUILD_${PC_TARGET} default fnconfig.ini"
        cp "${target_cfg}" "${GENERATED_ASSET_ROOT}/fnconfig.ini"
    else
        echo "No BUILD_${PC_TARGET}/fnconfig.ini in the firmware tree; using the generic dist one" >&2
        cp "${dist_dir}/fnconfig.ini" "${GENERATED_ASSET_ROOT}/fnconfig.ini"
    fi
    force_boip_config
    python3 "${SCRIPT_DIR}/sanitize-apple-media.py" "${GENERATED_ASSET_ROOT}/data"
    printf '%s (%s)\n' "${PC_TARGET}" "$(git -C "${FUJINET_SRC}" rev-parse --short=9 HEAD 2>/dev/null || echo local)" \
        > "${GENERATED_ASSET_ROOT}/upstream-commit.txt"
}

copy_abi_output() {
    local abi="$1" dist_dir="$2"
    local lib_output="${dist_dir}/libfujinet.so"
    [[ -f "${lib_output}" ]] || fail "Expected shared library at ${lib_output}"
    mkdir -p "${GENERATED_JNI_ROOT}/${abi}"
    cp "${lib_output}" "${GENERATED_JNI_ROOT}/${abi}/libfujinet.so"
}

build_fujinet_for_abi() {
    local abi="$1"
    rm -rf "${CLONE_DIR}/build"
    export ANDROID_NDK_HOME="${NDK_DIR}"
    export FUJINET_SKIP_TESTS=1
    export CMAKE_BUILD_PARALLEL_LEVEL="${FN_JOBS:-8}"
    export ANDROID_ABI="${abi}"
    export ANDROID_PLATFORM="${ANDROID_PLATFORM:-android-26}"
    ANDROID_ABI_VALUE="${abi}"

    build_mbedtls

    (
        cd "${CLONE_DIR}"
        bash ./build.sh -cp "${PC_TARGET}"
    )
}

# --------------------------------------------------------------------------
while [[ $# -gt 0 ]]; do
    case "$1" in
        --abi) [[ $# -ge 2 ]] || fail "--abi requires a value"; REQUESTED_ABIS+=("$2"); shift 2 ;;
        --all-abis) BUILD_ALL_ABIS=1; shift ;;
        --refresh) REFRESH_CLONE=1; shift ;;
        -h|--help) usage; exit 0 ;;
        *) fail "Unknown argument: $1" ;;
    esac
done

if [[ "${BUILD_ALL_ABIS}" -eq 1 && "${#REQUESTED_ABIS[@]}" -gt 0 ]]; then
    fail "Use --all-abis or --abi, not both"
fi

mapfile -t ANDROID_ABIS_TO_BUILD < <(resolve_requested_abis)

NDK_DIR="$(resolve_ndk_dir)"
TOOLCHAIN_FILE="${NDK_DIR}/build/cmake/android.toolchain.cmake"
[[ -f "${TOOLCHAIN_FILE}" ]] || fail "Android toolchain file not found at ${TOOLCHAIN_FILE}"

mkdir -p "${WORK_ROOT}"
provide_firmware
export_firmware_version

need_mbedtls=0
for abi in "${ANDROID_ABIS_TO_BUILD[@]}"; do
    [[ -f "${MBEDTLS_INSTALL_ROOT}/${abi}/lib/libmbedcrypto.a" ]] || need_mbedtls=1
done
if [[ "${FN_PATCH_ONLY:-0}" -ne 1 && ( "${REFRESH_CLONE}" -eq 1 || "${need_mbedtls}" -eq 1 ) ]]; then
    prepare_mbedtls_source
    configure_mbedtls_for_android
fi

pids=()
for abi in "${ANDROID_ABIS_TO_BUILD[@]}"; do
    (
        CLONE_DIR="${WORK_ROOT}/stage-${abi}"
        stage_local_source
        apply_android_patches
        apply_local_patch_files
        if [[ "${FN_PATCH_ONLY:-0}" -ne 1 ]]; then
            build_fujinet_for_abi "${abi}"
            [[ -f "${CLONE_DIR}/build/dist/libfujinet.so" ]] || fail "no libfujinet.so for ${abi}"
        fi
    ) > "${WORK_ROOT}/build-${abi}.log" 2>&1 &
    pids+=("$!")
done
failed=0
for index in "${!pids[@]}"; do
    abi="${ANDROID_ABIS_TO_BUILD[${index}]}"
    if wait "${pids[${index}]}"; then
        echo "FujiNet ${abi}: done"
    else
        echo "FujiNet ${abi}: FAILED, the end of ${WORK_ROOT}/build-${abi}.log:" >&2
        tail -n 40 "${WORK_ROOT}/build-${abi}.log" >&2
        failed=1
    fi
done
[[ "${failed}" -eq 0 ]] || exit 1
if [[ "${FN_PATCH_ONLY:-0}" -eq 1 ]]; then
    echo "FN_PATCH_ONLY: staged and patched; not built."
    exit 0
fi

# Everything built: only now replace what the app packages.
rm -rf "${GENERATED_ASSET_ROOT}" "${GENERATED_JNI_ROOT}"
for index in "${!ANDROID_ABIS_TO_BUILD[@]}"; do
    abi="${ANDROID_ABIS_TO_BUILD[${index}]}"
    CLONE_DIR="${WORK_ROOT}/stage-${abi}"
    if [[ "${index}" == "0" ]]; then
        copy_shared_outputs "${CLONE_DIR}/build/dist"
    fi
    copy_abi_output "${abi}" "${CLONE_DIR}/build/dist"
done
printf '%s\n' "${ANDROID_ABIS_TO_BUILD[@]}" > "${GENERATED_ASSET_ROOT}/android-abis.txt"
echo "FujiNet runtime: ${ANDROID_ABIS_TO_BUILD[*]} from ${FUJINET_BUILD_DESCRIBE}"
