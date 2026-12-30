/*
 * android_pads -- the input devices Android reports, for the SDL shim.
 *
 * Kotlin feeds it on the UI thread. A device Android knows as a gamepad is
 * "mapped": button is an SDL_GamepadButton. Any other joystick (a plain HID
 * adapter) is raw: button is its index, 0 to 63.
 *
 * Copyright (C) 2026 Thomas Cherryhomes
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#pragma once

#include <cstdint>
#include <string>

namespace android_pads {

void Added(int device, const std::string& name, const std::string& descriptor, bool mapped);
void Removed(int device);
void Button(int device, int button, bool down);
/* axes: left x, y, right x, y (-1..1), left and right trigger (0..1), hat x, y. */
void Axes(int device, const float axes[8]);
/* The session's pad thread looks again at once. */
void Wake();
/* Everything up (the app lost the input focus). */
void ReleaseAll();

}  // namespace android_pads
