# Google Play checklist

`tools/release-play.sh` builds the signed bundle. It needs `keystore.properties`
in the repo root (`storeFile`, `storePassword`, `keyAlias=fujinet-go-apple2`,
`keyPassword`), which is never committed.

## Once

1. Create the app: "FujiNet Go Apple II", Game, Free.
2. Upload the bundle to **Internal testing** first and accept Play App Signing.
3. GitHub Pages: deploy from `main`, `/docs`. Privacy policy URL:
   https://fujinetwifi.github.io/fujinet-go-apple2/

## Store listing

- Text from `zapstore.yaml`, with a link to the source and "Apple's
  ROMs are not included."
- Screenshots: phone, 7" and 10" tablet, Android TV, showing CONFIG or homebrew
  only. The TV banner is `app/src/main/res/drawable-xhdpi/banner.png`.
- 512x512 icon and 1024x500 feature graphic.

## Declarations

- **Data safety**: nothing collected, nothing shared.
- **App access**: no account is needed, but the app shows only its menus until the
  user's own ROMs are imported. Say so, and offer the reviewer a video.
- **Ads**: none. **Audience**: 13+. **Rating**: emulator, no user content.
- **Foreground service, special use**: "Keeps the emulated Apple II and its
  FujiNet network connection running while another screen, such as the FujiNet
  web page, is in front." Attach a recording: start a game, press Home, show the
  notification, come back to the game.
- **Android TV**: opt in under Advanced settings, Form factors.

## Each release

- [ ] `versionCode` and `versionName` raised, CHANGELOG written.
- [ ] Unit tests, and device tests on a phone.
- [ ] A //e and a IIgs: CONFIG to a network boot, GS/OS, and a live game by touch and on a gamepad.
- [ ] First run on a clean install, over the last version, and on a TV.
- [ ] `tools/release-play.sh` passes.
