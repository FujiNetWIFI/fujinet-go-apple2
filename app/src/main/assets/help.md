# Getting started

FujiNet Go Apple II is an Apple II, or an Apple IIgs, with a FujiNet card in slot 7. The FujiNet runs inside the app, so the machine starts straight into CONFIG and can boot disks from the network.

1. **Import the ROMs.** Apple's ROMs are not part of the app. **Import ROMs…** takes your own, in any number of files, whatever their names. See [ROMs](#roms).
2. **Pick a disk in CONFIG.** Choose a host (the SD folder or a server on the network) and a disk image on it, and the machine boots it. See [FujiNet](#fujinet).
3. **Or bring a disk of your own.** **Disks** in the menu copies images into FujiNet's SD folder, for CONFIG to boot. See [Disks](#disks).
4. **Change the machine.** [Settings](#settings) has the model, the cards in the slots and the picture.

## This Help

The box at the top finds every section that has all the words you type. The **?** on a page opens the topic for that page.

# The screen

The picture is at the top, with the joystick and the keyboard under it. Hold the device sideways and the joystick moves to both sides of the picture. A small screen has room for the joystick or the keyboard: showing one puts the other away. The two buttons at the top choose what is shown, for upright and for sideways each.

The menu is the button with three lines; with a TV remote or a gamepad, press **Back**. The dot in the bar is lit while the machine's card is connected to FujiNet.

Messages (a disk imported, a gamepad connected) show for a few seconds over the picture.

## Reset and power

- **Power cycle** is the power switch: the machine starts again from nothing, FujiNet with it, and boots the card in slot 7 into CONFIG. It is the way out of a program.
- **Reset** is Control-Reset.

The menu also has the other key combinations of the machine that runs:

| Machine | Item | Keys | Does |
|---|---|---|---|
| Apple //e | Reboot | Control-Open Apple-Reset | Starts the machine again and leaves FujiNet running |
| Apple //e | Self-Test | Control-Closed Apple-Reset | Runs the ROM's test, up to a minute; Reset ends it |
| Apple IIgs | Reboot | Control-Command-Reset | Starts the machine again and leaves FujiNet running |
| Apple IIgs | Startup Options | Control-Option-Reset | The ROM's menu: the Control Panel, or standard settings |
| Apple IIgs | Desk Accessories | Control-Command-Esc | The Desk Accessories menu, with the Control Panel in it |

## Behind other apps

The machine and FujiNet keep running while you use another app, so a network session stays connected. A notification shows they are running. They are silent there unless **Sound behind other apps** is on in [Settings](#settings). **Shut down**, in the menu and in the notification, stops everything.

## On a TV

Many TVs have no file picker. There are two other ways to bring in ROMs and disks:

- **From a file manager app**: choose the file and open it with, or share it to, FujiNet Go Apple II.
- **From a computer**: copy the files to the TV's folder `Android/data/online.fujinet.go.apple2/files`, for example with `adb push`, then choose **Import ROMs…** or **Import disks to SD…** in the app. It takes them in and empties the folder.

A disk that you save from the app goes to the folder `exported` there. CONFIG boots disks from the network without any of this.

# Controllers and keys

The machine has a keyboard and one game port, which takes a joystick or two paddles. What is held lights up, whoever holds it, so the screen also shows what a gamepad or a keyboard does.

## The keyboard on the screen

It is the keyboard of the machine that runs: the //e's, or the IIgs's with its keypad. Where that would make keys too small for fingers, the same keys are in ten columns.

- **Shift**, **Control** and, on the IIgs, **Command** and **Option** wait for the next key, and let go after it. **Caps Lock** stays, and starts on, as on the //e.
- **Open Apple** and **Closed Apple** (option) of the //e are held as long as your finger is on them. A short tap makes them wait for the next key. They are the game port's buttons 0 and 1 too.
- A key that is held repeats.
- **Reset** works with **Control**, as on the real keyboard: tap Control, then Reset. With Open Apple or Command as well it is a reboot.

## The joystick and the paddles on the screen

- **The stick** moves from where your thumb comes down, as far as it goes: the machine reads a position. **ANALOG** turns it into a **DIGITAL** stick, which goes to the stop in eight directions, for games that want that.
- **Buttons 0 and 1** are beside it. A thumb laid across holds both.
- **JOYSTICK** changes it for the **PADDLES**. Turn a knob by going round it. It stays where you leave it. One paddle has the knob under one thumb and its button under the other; **0 AND 1** gives each hand a whole paddle, for two players.

**Swap sides** in Settings puts the stick, or paddle 0, under the right thumb.

## The mouse

The Apple IIgs has a mouse. On a touch screen the picture is its trackpad: move a finger to move the pointer, tap to click, tap twice to double-click, and tap then hold to drag. A second finger holds the button too.

With a real mouse, click the picture to give it to the IIgs. **Back** or <kbd>Ctrl+End</kbd> lets it go.

## Gamepads

USB and Bluetooth gamepads are picked up as they are connected.

| Gamepad | Joystick | Paddles |
|---|---|---|
| Left stick | the stick, as far as it goes | the knob |
| D-pad | the stick, to the stop | turns the knob |
| A | button 0 | the paddle's button |
| B | button 1 | |
| Guide, Back | the menu | the menu |

The first pad has the joystick, or paddle 0, and the second paddle 1. Or choose a port for each in **Controllers and keys**, which is remembered.

## TV remote

The arrows are the arrow keys and **OK** is Return, which is what CONFIG asks for. **Rewind** is Escape. For the other keys press **Play/Pause**, or choose **Keyboard** in the menu: the keyboard comes up under the picture, the arrows go from key to key and **OK** presses one. **Back** puts it away.

## Hardware keyboard

A keyboard types on the Apple II, and its Caps Lock key is the machine's, which starts on. The left <kbd>Alt</kbd> is Open Apple, or Command on the IIgs, and the right <kbd>Alt</kbd> is Closed Apple, or Option. The numeric keypad is the joystick:

| Control | Key |
|---|---|
| Joystick left, right, up, down | Keypad 4, 6, 8, 2 |
| Button 0, button 1 | Keypad 0, Keypad Enter |
| Paddle 0 left, right, button | Keypad 7, 9, 5 |
| Paddle 1 left, right, button | Keypad 1, 3, Keypad . |

The app keeps <kbd>F9</kbd> (joystick on the screen), <kbd>F11</kbd> (full screen), <kbd>F12</kbd> (menu) and <kbd>Ctrl+Shift+H</kbd> (Help).

## Map

Under **Map**, pick a control and press the key or the gamepad button it should have, or move the gamepad stick for a paddle's knob. A key or a button does one thing: giving it a new job takes it from the old one. The bin takes both off a control, and **Defaults** puts everything back. **Show bindings on the controls** writes them on the screen's controls.

# ROMs

**ROMs** in the menu lists every machine and what it still needs. A file can have any name: the app knows it by what is in it. A zip of several is fine, and so are the single chips of a ROM that MAME's sets have.

| Machine | Needs |
|---|---|
| Enhanced Apple //e, and most others | its system ROM (12K or 16K) and its video ROM (2K to 8K) |
| Apple IIgs | ROM 01 (128K) or ROM 03 (256K) |
| Mouse in slot 4 | the Mouse card's ROM |

ROMs that 1.x of this app had are taken over.

# Disks

## FujiNet's SD folder

**Import disks to SD…** copies disk images into FujiNet's SD folder. CONFIG lists them under the host **SD** and boots them. An image is a `.dsk`, `.do`, `.po`, `.2mg`, `.nib`, `.woz` or `.hdv` file, or a `.zip` of them.

A disk with the name of another one that is there gets a number, so nothing is written over.

## Apple IIgs drives

Besides the disks that FujiNet mounts, the IIgs has two 3.5" drives, two 5.25" drives and two hard disks. Choose a drive to put an image in it, and the eject button to take it out. The app works on its own copy, and what the IIgs writes goes into that copy. A hard disk is seen after a **Power cycle**.

**Start from** in Settings makes the hard disk the first one, before FujiNet.

## Saving a disk

The button beside an image saves a copy outside the app, with everything the machine has written to it. The bin deletes the app's copy.

# FujiNet

The FujiNet is FujiNet's own firmware, running inside the app. It is a SmartPort device on the card in slot 7, which the machine looks at first, so it boots into CONFIG.

## CONFIG

CONFIG is FujiNet's program for choosing what to boot: the SD folder and servers on the network. Its bottom lines say which keys do what.

## Configuration

**Configuration** opens FujiNet's own settings page: hosts, disks and the rest. Only this device can reach it.

**Restart FujiNet** starts FujiNet again, and the machine with it.

## The console log

**Console log** shows what FujiNet prints, following the end while you are at the bottom. **Copy** puts it on the clipboard.

## An external FujiNet

**External FujiNet** in Settings skips the built-in one: the app waits at the address you give, for example `0.0.0.0:1985`, for another FujiNet to connect to the card in slot 7. Point its SmartPort-over-SLIP client at this device. `0.0.0.0` takes connections from the network and `127.0.0.1` from this device only. Use that FujiNet's own page and log.

# Settings

## Machine

- **Model** is what the app is: eleven models, from the first Apple ][ to the Apple IIgs. A model without its ROMs opens the [ROMs](#roms) page.
- **Slots** hold the cards of every model but the IIgs. FujiNet belongs in slot 7. With **Disk II** in slot 6 the machine goes there if FujiNet has nothing to boot.

A change here restarts the machine.

## Apple IIgs

- **Speed**: 2.8 MHz is the normal one. 8 MHz and more are as with an accelerator card. A slow device may not reach the faster ones. It applies at once.
- **Expansion memory** is on top of what is built in.
- **ROM version** picks ROM 01 or ROM 03, once both are imported.
- **Start from** picks which of the slot 7 disks is first.

What the IIgs's own Control Panel sets is kept from one run to the next, and its clock is this device's.

## Picture

- **Video** is how an Apple II's picture is drawn: composite color, a television, an amber, green or white monitor, or an RGB card.
- **AppleColor RGB monitor** draws the IIgs's picture as Apple's own monitor did. GS/OS makes many of its colors from columns one dot wide, and that monitor blends them. Off, every dot is sharp.
- **Border** shows the IIgs's colored border.
- **TV aspect** shows the picture 4:3; off, with square pixels.
- **Smooth scaling** blends the pixels when the picture is stretched.
- **Full screen** hides the system's bars.

## Sound

- **Volume** is the machine's own, under the device's.
- **Sound behind other apps** keeps it audible while you use something else.

# Troubleshooting

- **FujiNet is not connected**: it is still starting, or it is external and has not connected yet. If it stays so, choose **Power cycle**.
- **"Check startup device!"** on the IIgs: there was nothing to boot. Choose **Power cycle**.
- **CONFIG does not come up**: slot 7 must have **FujiNet**.
- **An older model shows only its name**: the Apple ][+, the plain //e and their clones look for a Disk ][ alone, as they always have. Choose **Reset** in the menu, then type `PR#7` and Return. The original Apple ][ has no such command and cannot run CONFIG.
- **A model is greyed out**: a ROM is missing. See [ROMs](#roms).
- **Reset does nothing**: tap **Control** first.
- **The stick drifts, or a game steers by itself**: try the **DIGITAL** stick, or choose *None* for the gamepad in [Controllers and keys](#controllers-and-keys).
- **A program runs too fast on the IIgs**: set the speed to 2.8 MHz or 1 MHz.
- **No sound**: check both volumes. Another app may have the sound: leave this one and come back.
- **It stops in the background**: some devices stop apps to save power. Allow this one to run in the background in the device's battery settings.

# About and licenses

FujiNet Go Apple II is free software under the GNU General Public License, version 3 or later. Copyright © 2026 Thomas Cherryhomes.

- **The Apple II** is AppleWin's (GPL-2.0-or-later).
- **The Apple IIgs** is Kent Dickey's KEGS (GPL-3.0).
- **The FujiNet firmware** (GPL-3.0-or-later) runs inside the app.
- **Oboe** (Apache-2.0) plays the sound. **Mbed TLS** (Apache-2.0 or GPL-2.0-or-later) secures FujiNet's connections.
- **Apple's ROMs** are Apple's, and are not part of the app.

FujiNet Go Apple II is not made or endorsed by Apple.

[fujinet.online](https://fujinet.online/) · [Report an issue](https://github.com/FujiNetWIFI/fujinet-go-apple2/issues)
