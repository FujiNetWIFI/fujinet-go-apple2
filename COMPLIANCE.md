# Licensing and compliance

| Component | License | How it enters the build |
|---|---|---|
| This app | GPL-3.0-or-later | this repository |
| FujiNet Go Apple II Desktop's core (session, input, hosts, keyboards) | GPL-3.0-or-later | fetched at a fixed version by `tools/core/stage-core.sh` |
| AppleWin, `FujiNetWIFI/AppleWin` | GPL-2.0-or-later | the same, at the desktop's version of it |
| KEGS (Apple IIgs), Kent Dickey, from `digarok/gsplus` | GPL-3.0 | the same |
| FujiNet firmware | GPL-3.0-or-later | `libfujinet.so`, built by `tools/fujinet/build-fujinet.sh` |
| Mbed TLS | Apache-2.0 or GPL-2.0-or-later | built with the firmware |
| libyaml, minizip | MIT, zlib | in AppleWin's sources |
| Boost (headers only) | BSL-1.0 | from the build machine |
| Oboe, AndroidX, Jetpack Compose, Kotlin | Apache-2.0 | Gradle |

The combined work is distributed under **GPL-3.0**. This repository, with the
sources its scripts fetch, is the corresponding source.

## Changes to other people's code

- The desktop core, AppleWin and KEGS: the desktop's own edits, then
  `tools/core/patches/`, one file for each purpose.
- FujiNet firmware: `tools/fujinet/build-fujinet.sh` holds every change (a shared
  library, an entry point the app calls, Android's paths, and Mbed TLS).

## ROMs

No ROM of Apple's, or of a clone's maker, is in the app or in this repository. The
staging script leaves them out, and the core reads the user's own from the app's
private storage. What is built in is AppleWin's own firmware for its hard disk and
SmartPort cards, which is GPL.

FujiNet's disk images are changed too (`tools/fujinet/sanitize-apple-media.py`): an
Apple II ROM image that `autorun.po` and `mount-and-boot.po` carry for the Apple ///,
and the DOS 3.3 tracks of `blank.do`, are taken out.

`tools/release-play.sh` looks for the ROMs and for DOS 3.3 in every file of a release
before it passes.
