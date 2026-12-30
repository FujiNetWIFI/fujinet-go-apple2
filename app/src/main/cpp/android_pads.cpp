/*
 * android_pads -- see the header; and the SDL calls of compat/SDL3/SDL.h.
 *
 * Copyright (C) 2026 Thomas Cherryhomes
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#include "android_pads.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <memory>
#include <mutex>
#include <vector>

#include <SDL3/SDL.h>

namespace {

constexpr int BUTTONS = 64;

struct Device {
  SDL_JoystickID id = 0;
  std::string name;
  SDL_GUID guid{};
  bool mapped = false;
  bool present = true;
  bool keys[BUTTONS] = {};      // from key events
  Uint8 hat = 0;
  Sint16 axis[SDL_GAMEPAD_AXIS_COUNT] = {};

  // A pad's D-pad is a hat on most, keys on some.
  bool button(int b) const {
    if (b < 0 || b >= BUTTONS) return false;
    if (keys[b]) return true;
    if (!mapped) return false;
    switch (b) {
      case SDL_GAMEPAD_BUTTON_DPAD_UP: return hat & SDL_HAT_UP;
      case SDL_GAMEPAD_BUTTON_DPAD_DOWN: return hat & SDL_HAT_DOWN;
      case SDL_GAMEPAD_BUTTON_DPAD_LEFT: return hat & SDL_HAT_LEFT;
      case SDL_GAMEPAD_BUTTON_DPAD_RIGHT: return hat & SDL_HAT_RIGHT;
      default: return false;
    }
  }
};

std::mutex g_mutex;                 // a leaf: nothing is called with it held
std::condition_variable g_changed;
uint64_t g_serial = 0, g_seen = 0;
// Devices are never freed: gamepad_sdl.c may still hold a pointer to one that
// has gone. A pad that comes back reuses its entry.
std::vector<std::unique_ptr<Device>> g_devices;
std::deque<SDL_Event> g_events;

Device* find(SDL_JoystickID id) {
  for (auto& d : g_devices)
    if (d->id == id && d->present) return d.get();
  return nullptr;
}

void changed() { ++g_serial; g_changed.notify_all(); }

void post(uint32_t type, SDL_JoystickID which, int button = 0, int hat = 0, int value = 0) {
  SDL_Event ev{};
  ev.type = type;
  ev.jdevice.which = ev.gdevice.which = ev.gbutton.which = ev.jbutton.which = ev.jhat.which = which;
  ev.gbutton.button = ev.jbutton.button = static_cast<Uint8>(button);
  ev.jhat.hat = static_cast<Uint8>(hat);
  ev.jhat.value = static_cast<Uint8>(value);
  g_events.push_back(ev);
  if (g_events.size() > 1024) g_events.pop_front();   // no session is reading
  changed();
}

void post_button(const Device& d, int b, bool down) {
  post(d.mapped ? (down ? SDL_EVENT_GAMEPAD_BUTTON_DOWN : SDL_EVENT_GAMEPAD_BUTTON_UP)
                : (down ? SDL_EVENT_JOYSTICK_BUTTON_DOWN : SDL_EVENT_JOYSTICK_BUTTON_UP),
       d.id, b);
}

Sint16 to_axis(float v) {
  return static_cast<Sint16>(std::lround(std::clamp(v, -1.f, 1.f) * 32767.f));
}

void set_hat(Device& d, Uint8 hat) {
  if (hat == d.hat) return;
  if (!d.mapped) {
    d.hat = hat;
    post(SDL_EVENT_JOYSTICK_HAT_MOTION, d.id, 0, 0, hat);
    return;
  }
  bool before[4];
  for (int i = 0; i < 4; ++i) before[i] = d.button(SDL_GAMEPAD_BUTTON_DPAD_UP + i);
  d.hat = hat;
  for (int i = 0; i < 4; ++i) {
    const int b = SDL_GAMEPAD_BUTTON_DPAD_UP + i;
    if (d.button(b) != before[i]) post_button(d, b, !before[i]);
  }
}

}  // namespace

namespace android_pads {

void Added(int device, const std::string& name, const std::string& descriptor, bool mapped) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  const auto id = static_cast<SDL_JoystickID>(device);
  if (find(id)) return;
  auto d = std::make_unique<Device>();
  d->id = id;
  d->name = name;
  d->mapped = mapped;
  // Android's descriptor is a hash in hex: its first sixteen bytes name the
  // device from one run to the next, as SDL's GUID does.
  unsigned byte = 0;
  for (size_t i = 0; i < sizeof d->guid.data && 2 * i + 1 < descriptor.size(); ++i)
    if (std::sscanf(descriptor.c_str() + 2 * i, "%2x", &byte) == 1)
      d->guid.data[i] = static_cast<uint8_t>(byte);
  g_devices.push_back(std::move(d));
  post(SDL_EVENT_JOYSTICK_ADDED, id);
}

void Removed(int device) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  const auto id = static_cast<SDL_JoystickID>(device);
  if (Device* d = find(id)) {
    d->present = false;
    post(SDL_EVENT_JOYSTICK_REMOVED, id);
  }
}

void Button(int device, int button, bool down) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  Device* d = find(static_cast<SDL_JoystickID>(device));
  if (!d || button < 0 || button >= BUTTONS || d->keys[button] == down) return;
  const bool before = d->button(button);
  d->keys[button] = down;
  if (d->button(button) != before) post_button(*d, button, down);
}

void Axes(int device, const float axes[8]) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  Device* d = find(static_cast<SDL_JoystickID>(device));
  if (!d) return;
  bool moved = false;
  for (int i = 0; i < SDL_GAMEPAD_AXIS_COUNT; ++i) {
    const Sint16 v = to_axis(axes[i]);
    moved |= v != d->axis[i];
    d->axis[i] = v;
  }
  Uint8 hat = 0;
  if (axes[6] < -0.5f) hat |= SDL_HAT_LEFT;
  if (axes[6] > 0.5f) hat |= SDL_HAT_RIGHT;
  if (axes[7] < -0.5f) hat |= SDL_HAT_UP;
  if (axes[7] > 0.5f) hat |= SDL_HAT_DOWN;
  set_hat(*d, hat);
  if (moved) changed();
}

void Wake() {
  const std::lock_guard<std::mutex> lock(g_mutex);
  changed();
}

void ReleaseAll() {
  const std::lock_guard<std::mutex> lock(g_mutex);
  for (auto& d : g_devices) {
    if (!d->present) continue;
    for (int b = 0; b < BUTTONS; ++b)
      if (d->keys[b]) {
        d->keys[b] = false;
        if (!d->button(b)) post_button(*d, b, false);
      }
    set_hat(*d, 0);
    std::fill(std::begin(d->axis), std::end(d->axis), 0);
  }
  changed();
}

}  // namespace android_pads

/* ---- the SDL side, on the session's gamepad thread ------------------------ */

extern "C" {

SDL_JoystickID* SDL_GetJoysticks(int* count) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  g_events.clear();       // from before this session; the scan sees it all
  auto* ids = static_cast<SDL_JoystickID*>(std::calloc(g_devices.size() + 1, sizeof(SDL_JoystickID)));
  int n = 0;
  if (ids)
    for (auto& d : g_devices)
      if (d->present) ids[n++] = d->id;
  if (count) *count = n;
  return ids;
}

void SDL_free(void* mem) { std::free(mem); }

bool SDL_IsGamepad(SDL_JoystickID id) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  const Device* d = find(id);
  return d && d->mapped;
}

SDL_Gamepad* SDL_OpenGamepad(SDL_JoystickID id) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  return reinterpret_cast<SDL_Gamepad*>(find(id));
}
void SDL_CloseGamepad(SDL_Gamepad*) {}
SDL_Joystick* SDL_OpenJoystick(SDL_JoystickID id) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  return reinterpret_cast<SDL_Joystick*>(find(id));
}
void SDL_CloseJoystick(SDL_Joystick*) {}

// A device's name never changes, so its pointer stays good.
const char* SDL_GetGamepadName(SDL_Gamepad* pad) { return reinterpret_cast<Device*>(pad)->name.c_str(); }
const char* SDL_GetJoystickName(SDL_Joystick* joy) { return reinterpret_cast<Device*>(joy)->name.c_str(); }

SDL_GUID SDL_GetJoystickGUIDForID(SDL_JoystickID id) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  const Device* d = find(id);
  return d ? d->guid : SDL_GUID{};
}

void SDL_GUIDToString(SDL_GUID guid, char* dst, int dstsz) {
  if (dstsz < 1) return;
  dst[0] = '\0';
  for (int i = 0; i < 16 && 2 * i + 2 < dstsz; ++i)
    std::snprintf(dst + 2 * i, 3, "%02x", guid.data[i]);
}

bool SDL_GetGamepadButton(SDL_Gamepad* pad, SDL_GamepadButton button) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  return reinterpret_cast<Device*>(pad)->button(button);
}
Sint16 SDL_GetGamepadAxis(SDL_Gamepad* pad, SDL_GamepadAxis axis) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  return reinterpret_cast<Device*>(pad)->axis[axis];
}
int SDL_GetNumJoystickButtons(SDL_Joystick*) { return BUTTONS; }
bool SDL_GetJoystickButton(SDL_Joystick* joy, int button) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  return reinterpret_cast<Device*>(joy)->button(button);
}
int SDL_GetNumJoystickHats(SDL_Joystick*) { return 1; }
Uint8 SDL_GetJoystickHat(SDL_Joystick* joy, int hat) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  return hat == 0 ? reinterpret_cast<Device*>(joy)->hat : 0;
}
int SDL_GetNumJoystickAxes(SDL_Joystick*) { return 4; }
Sint16 SDL_GetJoystickAxis(SDL_Joystick* joy, int axis) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  return axis >= 0 && axis < 4 ? reinterpret_cast<Device*>(joy)->axis[axis] : 0;
}

bool SDL_PollEvent(SDL_Event* event) {
  const std::lock_guard<std::mutex> lock(g_mutex);
  g_seen = g_serial;
  if (g_events.empty()) return false;
  *event = g_events.front();
  g_events.pop_front();
  return true;
}

Uint64 SDL_GetTicks(void) {
  return static_cast<Uint64>(std::chrono::duration_cast<std::chrono::milliseconds>(
      std::chrono::steady_clock::now().time_since_epoch()).count());
}

void SDL_Delay(uint32_t ms) {
  std::unique_lock<std::mutex> lock(g_mutex);
  // A change between the last poll and here must not wait either.
  g_changed.wait_for(lock, std::chrono::milliseconds(ms), [] { return g_serial != g_seen; });
}

}  // extern "C"
