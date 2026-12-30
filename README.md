# FujiNet Go Apple II

An Apple II and an Apple IIgs with a [FujiNet](https://fujinet.online/) in them,
for Android phones, tablets and TVs. Boot into FujiNet's CONFIG, browse a network
host, boot a disk over the network and play others online, all in one app. The
Android sibling of
[FujiNet Go Apple II Desktop](https://github.com/FujiNetWIFI/fujinet-go-apple2-desktop).

- **The Apple \]\[ to the //e**, and their clones, are AppleWin's. **The Apple IIgs**
  is KEGS's.
- **FujiNet's own firmware** runs inside the app, in slot 7. The machine talks to it
  as a SmartPort card does.
- **Apple's ROMs are not included.** Import your own, under any names or in a `.zip`:
  the app knows them by what is in them. A model is there once its ROMs are.

## The machines

| | |
|---|---|
| Apple II | Original \]\[, \]\[+, J-Plus, //e, Enhanced //e, Pravets 82, 8M and 8A, Base64A, TK3000 //e; what is in slots 3 to 7; the video modes |
| Apple IIgs | ROM 01 or 03, 1 MHz to unlimited, up to 14 MB, the AppleColor RGB monitor, the border, two 3.5", two 5.25" and two hard disk drives, saved battery RAM |

## The controls

An analog or digital joystick, or two paddles, and the machine's own keyboard, are on
the screen. The picture is a trackpad for the IIgs's mouse. Gamepads, keyboards, mice
and TV remotes work as well, and the controls can be mapped to keys and buttons.

## Made for playing

- The machine keeps its own clock and is paced by the display, whatever the
  screen's rate.
- The controls are read just before each frame.
- Sound goes out on Android's low-latency path (AAudio, through Oboe).
- Pictures are drawn on the GPU, on their own thread.

## Building

JDK 21, the Android SDK (compile SDK 36), the NDK version named in
`tools/fujinet/build-fujinet.sh`, Boost's headers, `bash`, `git`, `python3`, `cmake`.
`local.properties` holds `sdk.dir`; `-Papple2BoostInclude=` names another place for
Boost.

```bash
tools/build.sh :app:assembleDebug                      # every ABI
tools/build.sh -Pabi=arm64-v8a :app:assembleDebug      # one, faster
tools/build.sh :app:testDebugUnitTest                  # unit tests
tools/build.sh :app:connectedDebugAndroidTest          # on a device, with ROMs imported
APPLE2_ROMS=~/roms tools/release-play.sh               # signed APK and AAB
```

The build fetches its own sources at fixed versions:

| What | Where it is pinned |
|---|---|
| The desktop app's session, input, hosts and keyboards | `tools/core/stage-core.sh` |
| AppleWin, KEGS | the desktop app at that version |
| FujiNet firmware, Mbed TLS | `tools/fujinet/build-fujinet.sh` |

What Android needs differently is in `tools/core/patches/`; the generated trees are
not committed. To change one, edit a copy of the staged tree and run
`tools/core/export-patches.sh`.

## Inside

| Part | Where |
|---|---|
| Picture, monitor and pacing | `app/src/main/cpp/display.cpp`, `pacer.h` |
| Sound | `app/src/main/cpp/audio_android.cpp` |
| Bridge to Kotlin | `app/src/main/cpp/jni_bridge.cpp` |
| Touch controls | `ui/ControlsView.kt`, `ui/Layout.kt`, `ui/ControllerArt.kt`, `ui/KeyCaps.kt` |
| ROMs and disks | `Roms.kt`, `Media.kt` |
| Menus and pages | `ui/Screens.kt`, `ui/DisksPage.kt`, `ui/RomsPage.kt` |
| Help | `app/src/main/assets/help.md` |

FujiNet dials the machine on port 1985. Its web page is on 64001, on the device alone.

## License

GPL-3.0; see [LICENSE](LICENSE), [COMPLIANCE.md](COMPLIANCE.md) and
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). "Apple", "Apple II" and "Apple IIgs"
name the machines; this project is not affiliated with or endorsed by Apple.
