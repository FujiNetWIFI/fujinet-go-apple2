# libapple2.so -- AppleWin, KEGS (the Apple IIgs) and the desktop's session
# layer, all staged into ../cpp-generated/apple2 by tools/core/stage-core.sh,
# plus the Android files here that stand in for the desktop's SDL audio device,
# SDL gamepads and debugger, and draw the picture.

cmake_minimum_required(VERSION 3.22.1)
project(apple2 C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# AGP's debug build is -O0 unless told otherwise, and an unoptimised core
# makes every timing measured on it worthless. Before any target.
add_compile_options($<IF:$<CONFIG:Debug>,-O2,-O3>)
add_link_options(-Wl,-z,max-page-size=16384 -Wl,--gc-sections)
add_compile_options(-ffunction-sections -fdata-sections -fvisibility=hidden)

set(GEN "${CMAKE_CURRENT_SOURCE_DIR}/../cpp-generated/apple2")
set(CORE "${GEN}/core")
set(AW "${GEN}/applewin")
set(KEGS "${GEN}/kegs")
if(NOT EXISTS "${GEN}/.source-info")
  message(FATAL_ERROR "${GEN} is not staged: run tools/core/stage-core.sh")
endif()
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${GEN}/.source-info")

find_package(oboe REQUIRED CONFIG)
find_package(ZLIB REQUIRED)

# ---- AppleWin: what its own top level would have set, as the desktop does ------
set(FUJINET_GO_DESKTOP ON)      # no libslirp, no libpcap
add_compile_definitions(NO_REGPARM)
add_compile_options(-Wno-switch -Wno-multichar -Wno-psabi)

# Boost, headers only, from the host. Through a directory with nothing else in
# it: /usr/include itself would hide the NDK's headers.
if(NOT APPLE2_BOOST_INCLUDE_DIR)
  find_path(APPLE2_BOOST_INCLUDE_DIR NAMES boost/version.hpp
    PATHS /usr/include /usr/local/include /opt/homebrew/include
    NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH)
endif()
if(NOT APPLE2_BOOST_INCLUDE_DIR)
  message(FATAL_ERROR "Boost's headers are not here: install them, or -Papple2BoostInclude=/path/to/include")
endif()
set(Boost_INCLUDE_DIRS "${CMAKE_BINARY_DIR}/boost")
file(MAKE_DIRECTORY "${Boost_INCLUDE_DIRS}")
file(CREATE_LINK "${APPLE2_BOOST_INCLUDE_DIR}/boost" "${Boost_INCLUDE_DIRS}/boost" SYMBOLIC)

function(applewin_part dir)
  string(REPLACE "/" "-" name "${dir}")
  add_subdirectory("${AW}/${dir}" "aw-${name}")
endfunction()


add_compile_definitions("$<$<CONFIG:DEBUG>:_DEBUG>")
include_directories("${AW}/source")
include_directories(SYSTEM "${Boost_INCLUDE_DIRS}")
applewin_part(libyaml)
applewin_part(minizip)
applewin_part(source/linux/libwindows)
applewin_part(source)
file(GLOB ROM_LOADER CONFIGURE_DEPENDS "${GEN}/generated/*.cpp")
add_library(apple2roms STATIC ${ROM_LOADER})
target_include_directories(apple2roms PUBLIC "${GEN}/generated")
applewin_part(source/frontends/common2)
applewin_part(source/frontends/libretro)


# ---- the Apple IIgs (core/iigs/CMakeLists.txt) ----------------------------------
set(IIGS "${CORE}/iigs")
set(KEGS_SOURCES)
foreach(name adb applesingle clock config debugger doc dyna_filt dyna_type
             dyna_validate dynapro engine_c iwm mockingboard moremem paddles scc
             scc_socket_driver scc_unixdriver sim65816 smartport sound undeflate
             unshk video voc woz)
  list(APPEND KEGS_SOURCES "${KEGS}/${name}.c")
endforeach()
add_library(iigscore STATIC ${KEGS_SOURCES}
  "${IIGS}/iigs_smartport.c" "${IIGS}/iigs_host.c" "${IIGS}/iigs_debug.c"
  "${IIGS}/iigs_slip.cpp" "${IIGS}/iigs_roms.cpp")
target_include_directories(iigscore PRIVATE "${IIGS}" "${KEGS}" "${CORE}/applewin"
  "${CORE}/src" "${CORE}/include" "${AW}/source")
target_compile_definitions(iigscore PRIVATE _GNU_SOURCE)
set_source_files_properties(${KEGS_SOURCES} "${IIGS}/iigs_smartport.c" PROPERTIES COMPILE_OPTIONS
  "-w;-include;${IIGS}/kegs_prefix.h;-fno-strict-aliasing")
set_source_files_properties("${IIGS}/iigs_host.c" "${IIGS}/iigs_debug.c" PROPERTIES COMPILE_OPTIONS
  "-fno-strict-aliasing")
set_source_files_properties("${IIGS}/iigs_slip.cpp" PROPERTIES COMPILE_DEFINITIONS
  "DEV_RELAY_SLIP=TRUE;SLIP_PROTOCOL_NET=1")
target_link_libraries(iigscore PUBLIC apple2roms PRIVATE appleii)

# ---- the session: the desktop's list (core/CMakeLists.txt) less audio_sdl.c, the
# debugger and the Help. gamepad_sdl.c is compiled over compat/SDL3/. -------------
set(SESSION "${CORE}/src")
add_library(apple2 SHARED
  "${CORE}/applewin/apple2_host.cpp"
  "${SESSION}/session.c" "${SESSION}/crt.c" "${SESSION}/machine.c"
  "${SESSION}/iigs_keys.c" "${SESSION}/settings.c" "${SESSION}/paths.c"
  "${SESSION}/input_map.c" "${SESSION}/input.c" "${SESSION}/bindings.c"
  "${SESSION}/hid_keys.c" "${SESSION}/pad_assign.c" "${SESSION}/controls.c"
  "${SESSION}/apple2_keyboard.c" "${SESSION}/gamepad_sdl.c" "${SESSION}/fujinet_runtime.c"
  android_pads.cpp audio_android.cpp debug_none.c display.cpp jni_bridge.cpp)
target_compile_definitions(apple2 PRIVATE _GNU_SOURCE
  APPLE2_DEV_FUJINET_OUT="" APPLE2_SOURCE_SYMBOLS_DIR=""
  APPLE2_INSTALL_DATADIR="" APPLE2_INSTALL_LIBDIR="")
target_include_directories(apple2 PRIVATE
  "${CMAKE_CURRENT_SOURCE_DIR}" "${CMAKE_CURRENT_SOURCE_DIR}/audio"
  "${CMAKE_CURRENT_SOURCE_DIR}/compat" "${CORE}/include" "${CORE}/applewin"
  "${SESSION}" "${CORE}/debugger" "${IIGS}" "${AW}/source"
  "${AW}/source/frontends/libretro/libretro-common/include")
target_link_libraries(apple2 PRIVATE iigscore applewin_libretro ZLIB::ZLIB
  oboe::oboe android log EGL GLESv3 dl m)
