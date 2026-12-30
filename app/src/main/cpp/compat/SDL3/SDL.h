/*
 * The few SDL3 joystick calls the desktop's gamepad_sdl.c makes, answered from
 * Android's input devices (android_pads.cpp). So that file is compiled as it
 * is, and port assignment, bindings, Map, hot-plug lines and the analog roles
 * are the desktop's own. There is no SDL in this app.
 *
 * SDL_Delay wakes early when a pad moves: the desktop's 16 ms poll would add
 * up to a frame of lag.
 *
 * Copyright (C) 2026 Thomas Cherryhomes
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#ifndef FNGO_SDL_SHIM_H
#define FNGO_SDL_SHIM_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef uint8_t  Uint8;
typedef int16_t  Sint16;
typedef uint64_t Uint64;
typedef uint32_t SDL_JoystickID;
typedef struct { uint8_t data[16]; } SDL_GUID;
typedef struct SDL_Gamepad SDL_Gamepad;
typedef struct SDL_Joystick SDL_Joystick;

typedef enum {
    SDL_GAMEPAD_BUTTON_SOUTH = 0, SDL_GAMEPAD_BUTTON_EAST, SDL_GAMEPAD_BUTTON_WEST,
    SDL_GAMEPAD_BUTTON_NORTH, SDL_GAMEPAD_BUTTON_BACK, SDL_GAMEPAD_BUTTON_GUIDE,
    SDL_GAMEPAD_BUTTON_START, SDL_GAMEPAD_BUTTON_LEFT_STICK, SDL_GAMEPAD_BUTTON_RIGHT_STICK,
    SDL_GAMEPAD_BUTTON_LEFT_SHOULDER, SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER,
    SDL_GAMEPAD_BUTTON_DPAD_UP, SDL_GAMEPAD_BUTTON_DPAD_DOWN,
    SDL_GAMEPAD_BUTTON_DPAD_LEFT, SDL_GAMEPAD_BUTTON_DPAD_RIGHT,
    SDL_GAMEPAD_BUTTON_COUNT
} SDL_GamepadButton;

typedef enum {
    SDL_GAMEPAD_AXIS_LEFTX = 0, SDL_GAMEPAD_AXIS_LEFTY,
    SDL_GAMEPAD_AXIS_RIGHTX, SDL_GAMEPAD_AXIS_RIGHTY,
    SDL_GAMEPAD_AXIS_LEFT_TRIGGER, SDL_GAMEPAD_AXIS_RIGHT_TRIGGER,
    SDL_GAMEPAD_AXIS_COUNT
} SDL_GamepadAxis;

#define SDL_HAT_CENTERED  0
#define SDL_HAT_UP        1
#define SDL_HAT_RIGHT     2
#define SDL_HAT_DOWN      4
#define SDL_HAT_LEFT      8
#define SDL_HAT_RIGHTUP   (SDL_HAT_RIGHT | SDL_HAT_UP)
#define SDL_HAT_RIGHTDOWN (SDL_HAT_RIGHT | SDL_HAT_DOWN)
#define SDL_HAT_LEFTUP    (SDL_HAT_LEFT | SDL_HAT_UP)
#define SDL_HAT_LEFTDOWN  (SDL_HAT_LEFT | SDL_HAT_DOWN)

enum {
    SDL_EVENT_JOYSTICK_ADDED = 1, SDL_EVENT_JOYSTICK_REMOVED,
    SDL_EVENT_GAMEPAD_ADDED, SDL_EVENT_GAMEPAD_REMOVED,
    SDL_EVENT_GAMEPAD_BUTTON_DOWN, SDL_EVENT_GAMEPAD_BUTTON_UP,
    SDL_EVENT_JOYSTICK_BUTTON_DOWN, SDL_EVENT_JOYSTICK_BUTTON_UP,
    SDL_EVENT_JOYSTICK_HAT_MOTION
};

typedef struct {
    uint32_t type;
    struct { SDL_JoystickID which; } jdevice, gdevice;
    struct { SDL_JoystickID which; Uint8 button; } gbutton, jbutton;
    struct { SDL_JoystickID which; Uint8 hat, value; } jhat;
} SDL_Event;

#define SDL_INIT_JOYSTICK 1u
#define SDL_INIT_GAMEPAD  2u
#define SDL_HINT_NO_SIGNAL_HANDLERS ""
#define SDL_HINT_JOYSTICK_ALLOW_BACKGROUND_EVENTS ""
#define SDL_HINT_JOYSTICK_HIDAPI ""

static inline bool SDL_SetHint(const char *name, const char *value)
{ (void)name; (void)value; return true; }
static inline bool SDL_InitSubSystem(uint32_t flags) { (void)flags; return true; }
static inline void SDL_QuitSubSystem(uint32_t flags) { (void)flags; }
static inline const char *SDL_GetError(void) { return ""; }

/* The desktop's mapping database: Android's own mappings stand in for it. */
typedef struct SDL_IOStream SDL_IOStream;
static inline SDL_IOStream *SDL_IOFromConstMem(const void *mem, size_t size)
{ (void)size; return (SDL_IOStream *)(uintptr_t)mem; }
static inline int SDL_AddGamepadMappingsFromIO(SDL_IOStream *src, bool close)
{ (void)src; (void)close; return 0; }

SDL_JoystickID *SDL_GetJoysticks(int *count);
void SDL_free(void *mem);
bool SDL_IsGamepad(SDL_JoystickID id);
SDL_Gamepad *SDL_OpenGamepad(SDL_JoystickID id);
void SDL_CloseGamepad(SDL_Gamepad *pad);
SDL_Joystick *SDL_OpenJoystick(SDL_JoystickID id);
void SDL_CloseJoystick(SDL_Joystick *joy);
const char *SDL_GetGamepadName(SDL_Gamepad *pad);
const char *SDL_GetJoystickName(SDL_Joystick *joy);
SDL_GUID SDL_GetJoystickGUIDForID(SDL_JoystickID id);
void SDL_GUIDToString(SDL_GUID guid, char *dst, int dstsz);
bool SDL_GetGamepadButton(SDL_Gamepad *pad, SDL_GamepadButton button);
Sint16 SDL_GetGamepadAxis(SDL_Gamepad *pad, SDL_GamepadAxis axis);
int SDL_GetNumJoystickButtons(SDL_Joystick *joy);
bool SDL_GetJoystickButton(SDL_Joystick *joy, int button);
int SDL_GetNumJoystickHats(SDL_Joystick *joy);
Uint8 SDL_GetJoystickHat(SDL_Joystick *joy, int hat);
int SDL_GetNumJoystickAxes(SDL_Joystick *joy);
Sint16 SDL_GetJoystickAxis(SDL_Joystick *joy, int axis);
bool SDL_PollEvent(SDL_Event *event);
void SDL_Delay(uint32_t ms);
Uint64 SDL_GetTicks(void);

#ifdef __cplusplus
}
#endif

#endif
