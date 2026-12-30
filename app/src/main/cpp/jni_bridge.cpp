/*
 * jni_bridge -- online.fujinet.go.apple2.core.Native, over apple2session.h
 * and display.h. No behaviour lives here beyond marshalling and one lock.
 *
 * The lock: starting and stopping the machine takes it alone; a call that
 * needs the machine takes it shared and gives up when it cannot have it at
 * once, so the UI thread never waits for a start.
 *
 * Copyright (C) 2026 Thomas Cherryhomes
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#include <android/native_window_jni.h>
#include <jni.h>

#include <mutex>
#include <shared_mutex>
#include <string>
#include <vector>

#include "apple2session.h"
#include "bindings.h"
#include "android_pads.h"
#include "audio_android.h"
#include "display.h"

#define FN(ret, name) \
  extern "C" JNIEXPORT ret JNICALL Java_online_fujinet_go_apple2_core_Native_##name

namespace {

apple2session* g = nullptr;             // made once, never freed
std::shared_timed_mutex g_machine;

struct Machine {                       // the machine is there and stays there
  std::shared_lock<std::shared_timed_mutex> lock{g_machine, std::try_to_lock};
  explicit operator bool() const { return g && lock.owns_lock() && apple2session_is_running(g); }
};

std::string Str(JNIEnv* env, jstring s) {
  if (!s) return "";
  const char* c = env->GetStringUTFChars(s, nullptr);
  std::string r(c ? c : "");
  if (c) env->ReleaseStringUTFChars(s, c);
  return r;
}

// Not NewStringUTF: it aborts on bytes that are not UTF-8, and a log or a file
// name can hold any.
jstring JStr(JNIEnv* env, const std::string& s) {
  std::u16string out;
  out.reserve(s.size());
  for (size_t i = 0; i < s.size();) {
    const auto c = static_cast<unsigned char>(s[i]);
    const int n = c < 0x80 ? 1 : (c >> 5) == 6 ? 2 : (c >> 4) == 14 ? 3 : (c >> 3) == 30 ? 4 : 0;
    uint32_t cp = n == 1 ? c : n ? c & (0x7F >> n) : 0;
    bool ok = n && i + n <= s.size();
    for (int k = 1; ok && k < n; ++k) {
      const auto d = static_cast<unsigned char>(s[i + k]);
      ok = (d & 0xC0) == 0x80;
      cp = cp << 6 | (d & 0x3F);
    }
    if (!ok || cp > 0x10FFFF) { out.push_back(0xFFFD); ++i; continue; }
    if (cp >= 0x10000) {
      out.push_back(static_cast<char16_t>(0xD800 + ((cp - 0x10000) >> 10)));
      out.push_back(static_cast<char16_t>(0xDC00 + ((cp - 0x10000) & 0x3FF)));
    } else out.push_back(static_cast<char16_t>(cp));
    i += n;
  }
  return env->NewString(reinterpret_cast<const jchar*>(out.data()), static_cast<jsize>(out.size()));
}
jstring JStr(JNIEnv* env, const char* s) { return s ? JStr(env, std::string(s)) : nullptr; }

jboolean B(bool v) { return v ? JNI_TRUE : JNI_FALSE; }

}  // namespace

/* ---- lifecycle (on the session's worker thread) ----------------------------- */

FN(jboolean, create)(JNIEnv* env, jobject, jstring config_dir, jstring data_dir) {
  if (g) return JNI_TRUE;
  const std::string config = Str(env, config_dir), data = Str(env, data_dir);
  setenv("HOME", data.c_str(), 1);                // AppleWin will not start without one
  apple2session_paths paths{};
  paths.config_dir = config.c_str();
  paths.data_dir = data.c_str();
  paths.fujinet_lib = "libfujinet.so";            // the app's own, by the linker's search
  g = apple2session_new(&paths);
  if (g) {
    display::SetOptions(apple2session_get_int(g, "smooth", 0), apple2session_get_int(g, "aspect", 0) == 0,
                        apple2session_get_int(g, "iigs_monitor", 1));
    AudioSetVolume(apple2session_get_int(g, "volume", 100));
    display::Start(g);
  }
  return B(g);
}

namespace {
bool Start() {
  apple2session_start_opts opts;
  apple2session_default_opts(g, &opts);
  display::MachineStarting();
  if (apple2session_start(g, &opts) == 0) return true;
  display::MachineStopped();
  return false;
}
void Stop() {
  apple2session_stop(g);
  display::MachineStopped();
}
}  // namespace

FN(jboolean, start)(JNIEnv*, jobject) {
  const std::unique_lock lock(g_machine);
  return B(g && (apple2session_is_running(g) || Start()));
}
/* What the settings say now: another machine, other cards, another FujiNet. */
FN(jboolean, restart)(JNIEnv*, jobject) {
  const std::unique_lock lock(g_machine);
  if (!g) return JNI_FALSE;
  if (apple2session_is_running(g)) Stop();
  return B(Start());
}
/* The power switch: memory is lost, and FujiNet starts again too. */
FN(void, powerCycle)(JNIEnv*, jobject) {
  const std::unique_lock lock(g_machine);
  if (g && apple2session_is_running(g)) apple2session_sysaction_fire(g, APPLE2SESSION_SYSACT_POWER);
}
FN(void, stop)(JNIEnv*, jobject) {
  const std::unique_lock lock(g_machine);
  if (!g) return;
  Stop();
  apple2session_settings_flush(g);
}

FN(jboolean, isRunning)(JNIEnv*, jobject) { return B(g && apple2session_is_running(g)); }
FN(jstring, lastError)(JNIEnv* env, jobject) { return JStr(env, g ? apple2session_last_error(g) : "no session"); }

/* The reset key. */
FN(void, warmReset)(JNIEnv*, jobject) { if (const Machine m; m) apple2session_reset(g, 0); }
/* The key combinations that the running machine answers: "id\tname\tlabel". */
FN(jstring, combo)(JNIEnv* env, jobject, jint i) {
  const Machine m;
  const apple2session_combo* c = m ? apple2session_combo_at(g, i) : nullptr;
  if (!c) return nullptr;
  return JStr(env, std::to_string(c->id) + "\t" + c->name + "\t" + c->label);
}
FN(void, comboRun)(JNIEnv*, jobject, jint id) {
  if (const Machine m; m) apple2session_combo_run(g, static_cast<apple2session_combo_id>(id));
}

/* ---- the machines and their cards ---------------------------------------------- */

/* Which: 0 machines, 3 to 7 a slot's cards, 1 video modes, 2 the IIgs's speeds,
 * 8 its memory sizes, 9 its drives. Null past the end. */
FN(jstring, optionName)(JNIEnv* env, jobject, jint which, jint i) {
  switch (which) {
    case 0: return JStr(env, apple2session_machine_name(i));
    case 1: return JStr(env, apple2session_video_mode_name(i));
    case 2: return JStr(env, apple2session_iigs_speed_name(i));
    case 3: return JStr(env, apple2session_slot3_name(i));
    case 4: return JStr(env, apple2session_slot4_name(i));
    case 5: return JStr(env, apple2session_slot5_name(i));
    case 6: return JStr(env, apple2session_slot6_name(i));
    case 7: return JStr(env, apple2session_slot7_name(i));
    case 8: return JStr(env, apple2session_iigs_memory_name(i));
    case 9: return JStr(env, apple2session_iigs_drive_name(i));
    default: return nullptr;
  }
}
FN(jint, iigsMemorySize)(JNIEnv*, jobject, jint i) { return apple2session_iigs_memory_size(i); }
FN(void, iigsSetSpeed)(JNIEnv*, jobject, jint speed) { if (g) apple2session_iigs_set_speed(g, speed); }
FN(void, iigsSetBorder)(JNIEnv*, jobject, jboolean on) { if (g) apple2session_iigs_set_border(g, on); }
FN(jdouble, iigsMhz)(JNIEnv*, jobject) { return g ? apple2session_iigs_mhz(g) : 0.0; }
/* Null, or what is wrong with the file; "" takes the disk out. */
FN(jstring, iigsSetDisk)(JNIEnv* env, jobject, jint drive, jstring path) {
  if (!g) return JStr(env, "no session");
  return apple2session_iigs_set_disk(g, drive, Str(env, path).c_str()) == 0 ? nullptr
                                                                          : JStr(env, apple2session_last_error(g));
}
FN(jstring, iigsDisk)(JNIEnv* env, jobject, jint drive) { return JStr(env, g ? apple2session_iigs_disk(g, drive) : ""); }
FN(jstring, romsPath)(JNIEnv* env, jobject) { return JStr(env, g ? apple2session_roms_path(g) : ""); }
FN(jstring, sdPath)(JNIEnv* env, jobject) { return JStr(env, g ? apple2session_sd_path(g) : ""); }

/* ---- picture and sound ------------------------------------------------------- */

FN(void, setSurface)(JNIEnv* env, jobject, jobject surface) {
  display::SetWindow(surface ? ANativeWindow_fromSurface(env, surface) : nullptr);
}
FN(void, setSurfaceSize)(JNIEnv*, jobject, jint w, jint h) { display::SetSize(w, h); }
FN(void, setDisplayOptions)(JNIEnv*, jobject, jboolean smooth, jboolean aspect, jboolean monitor) {
  if (g) {
    apple2session_set_int(g, "smooth", smooth ? 1 : 0);
    apple2session_set_int(g, "aspect", aspect ? 0 : 1);
    apple2session_set_int(g, "iigs_monitor", monitor ? 1 : 0);
  }
  display::SetOptions(smooth, aspect, monitor);
}
FN(void, setVisible)(JNIEnv*, jobject, jboolean on) { display::SetVisible(on); }
FN(jstring, report)(JNIEnv* env, jobject) { return JStr(env, g ? display::Report() : ""); }
FN(jstring, checkMonitor)(JNIEnv* env, jobject) { return JStr(env, display::CheckMonitor()); }
FN(jlong, frameCount)(JNIEnv*, jobject) { return g ? static_cast<jlong>(apple2session_frame_count(g)) : 0; }
/* Width, height, then the pixels. */
FN(jintArray, screenshot)(JNIEnv* env, jobject) {
  if (!g) return nullptr;
  std::vector<uint32_t> px(2 + APPLE2SESSION_FB_MAX_WIDTH * APPLE2SESSION_FB_MAX_HEIGHT);
  uint64_t serial = 0;
  int w = 0, h = 0;
  if (!apple2session_copy_frame(g, px.data() + 2, &serial, &w, &h)) return nullptr;
  const jsize n = 2 + w * h;
  for (jsize i = 2; i < n; ++i) px[i] |= 0xFF000000u;
  px[0] = static_cast<uint32_t>(w);
  px[1] = static_cast<uint32_t>(h);
  jintArray out = env->NewIntArray(n);
  if (out) env->SetIntArrayRegion(out, 0, n, reinterpret_cast<const jint*>(px.data()));
  return out;
}
FN(void, setVolume)(JNIEnv*, jobject, jint percent) {
  if (g) apple2session_set_int(g, "volume", percent);
  AudioSetVolume(percent);
}
FN(void, setGain)(JNIEnv*, jobject, jfloat gain) { AudioSetGain(gain); }

/* ---- settings ------------------------------------------------------------------ */

FN(jint, getInt)(JNIEnv* env, jobject, jstring key, jint def) {
  return g ? apple2session_get_int(g, Str(env, key).c_str(), def) : def;
}
FN(void, setInt)(JNIEnv* env, jobject, jstring key, jint value) {
  if (g) apple2session_set_int(g, Str(env, key).c_str(), value);
}
FN(jstring, getStr)(JNIEnv* env, jobject, jstring key, jstring def) {
  const std::string d = Str(env, def);
  return JStr(env, g ? apple2session_get_str(g, Str(env, key).c_str(), d.c_str()) : d.c_str());
}
FN(void, setStr)(JNIEnv* env, jobject, jstring key, jstring value) {
  if (g) apple2session_set_str(g, Str(env, key).c_str(), Str(env, value).c_str());
}
FN(void, flush)(JNIEnv*, jobject) { if (g) apple2session_settings_flush(g); }

/* ---- the game port and the mouse ------------------------------------------------- */

FN(void, press)(JNIEnv*, jobject, jint target, jboolean down) { if (g) apple2session_press(g, target, down); }
FN(void, stick)(JNIEnv*, jobject, jfloat x, jfloat y) { if (g) apple2session_pointer_set(g, x, y); }
FN(void, knob)(JNIEnv*, jobject, jint paddle, jfloat value) { if (g) apple2session_knob_set(g, paddle, value); }
FN(void, mouse)(JNIEnv*, jobject, jint dx, jint dy, jboolean button) {
  if (const Machine m; m) apple2session_mouse(g, dx, dy, button);
}
FN(void, releaseAll)(JNIEnv*, jobject) {
  if (!g) return;
  apple2session_release_all(g);
  apple2session_pointer_release(g);
  apple2session_keyboard_release(g);
}
FN(void, setControllerMode)(JNIEnv*, jobject, jint mode) { if (g) apple2session_set_controller_mode(g, mode); }

/* What the controls' art follows, in one call: the held targets as bits, the pad
 * generation, running, a IIgs, the FujiNet link and slot, the controller mode;
 * and PDL0 and PDL1 in `axes`. */
FN(void, controls)(JNIEnv* env, jobject, jintArray out, jfloatArray axes) {
  jint v[7] = {};
  jfloat a[2] = {};
  if (g) {
    for (int t = 0; t < APPLE2_TARGET_COUNT; ++t)
      if (apple2session_target_held(g, t)) v[0] |= 1 << t;
    v[1] = static_cast<jint>(apple2session_gamepad_generation(g));
    v[6] = apple2session_controller_mode(g);
    apple2session_axes_get(g, &a[0], &a[1]);
    if (const Machine m; m) {
      v[2] = 1;
      v[3] = apple2session_is_iigs(g);
      v[4] = apple2session_fujinet_link(g);
      v[5] = apple2session_fujinet_slot(g);
    }
  }
  env->SetIntArrayRegion(out, 0, 7, v);
  env->SetFloatArrayRegion(axes, 0, 2, a);
}

/* ---- keyboards ---------------------------------------------------------------------- */

/* A hardware key: the bindings have the first look. */
FN(void, key)(JNIEnv*, jobject, jint keysym, jint unicode, jboolean down, jboolean ctrl, jboolean shift) {
  if (!g) return;
  if (keysym == APPLE2SESSION_KEYSYM_F9 || keysym == APPLE2SESSION_KEYSYM_F11 || keysym == APPLE2SESSION_KEYSYM_F12) return;
  if (apple2session_input_key(g, static_cast<uint32_t>(keysym), down, ctrl)) return;
  if (const Machine m; m)
    apple2session_key(g, down, static_cast<uint32_t>(keysym), static_cast<uint32_t>(unicode), ctrl, shift);
}
FN(jint, keysymFromEvdev)(JNIEnv*, jobject, jint code) {
  return static_cast<jint>(apple2session_keysym_from_evdev(static_cast<unsigned>(code)));
}
FN(jstring, keysymName)(JNIEnv* env, jobject, jint keysym) {
  char name[64] = "";
  apple2session_keysym_name(static_cast<uint32_t>(keysym), name, sizeof name);
  return JStr(env, name);
}
/* The on-screen keyboard: a cap a line, "legend\tshifted\tx\ty\tw\th\tkind\tnotch w\tnotch h",
 * after a line with the whole width and height. */
FN(jstring, keyboard)(JNIEnv* env, jobject) {
  int n = 0;
  float w = 0, h = 0;
  const apple2_keycap* caps = apple2session_keyboard_layout(g, &n, &w, &h);
  std::string s = std::to_string(w) + "\t" + std::to_string(h);
  for (int i = 0; i < n; ++i) {
    const apple2_keycap& c = caps[i];
    s += "\n";
    s += c.legend ? c.legend : "";
    s += "\t";
    s += c.shifted ? c.shifted : "";
    for (const float v : {c.xpos, c.ypos, c.width, c.height}) s += "\t" + std::to_string(v);
    s += "\t" + std::to_string(c.kind);
    for (const float v : {c.notch_w, c.notch_h}) s += "\t" + std::to_string(v);
  }
  return JStr(env, s);
}
FN(void, keyboardPress)(JNIEnv*, jobject, jint cap, jboolean down) {
  if (const Machine m; m) apple2session_keyboard_press(g, cap, down);
}
FN(void, keyboardRepeat)(JNIEnv*, jobject, jint cap) {
  if (const Machine m; m) apple2session_keyboard_repeat(g, cap);
}
FN(void, keyboardRelease)(JNIEnv*, jobject) { if (g) apple2session_keyboard_release(g); }
/* A cap each: bit 0 down, bit 1 latched. */
FN(void, keyboardHeld)(JNIEnv* env, jobject, jintArray out) {
  const jsize n = env->GetArrayLength(out);
  std::vector<jint> v(static_cast<size_t>(n));
  if (g) for (jsize i = 0; i < n; ++i) v[i] = apple2session_keyboard_held(g, i);
  env->SetIntArrayRegion(out, 0, n, v.data());
}

/* ---- bindings --------------------------------------------------------------------- */

FN(jstring, targetName)(JNIEnv* env, jobject, jint target) { return JStr(env, bindings_target_label(target)); }
FN(jint, bindingKey)(JNIEnv*, jobject, jint target) { return static_cast<jint>(bindings_target_keysym(target)); }
FN(jint, bindingButton)(JNIEnv*, jobject, jint target) { return bindings_target_pad(target); }
/* Both answer with the control it was taken from, or "". */
FN(jstring, bindKey)(JNIEnv* env, jobject, jint target, jint keysym) {
  int stolen = -1;
  if (g) bindings_set_keysym(g, target, static_cast<uint32_t>(keysym), &stolen);
  return JStr(env, stolen >= 0 ? bindings_target_label(stolen) : "");
}
FN(jstring, bindButton)(JNIEnv* env, jobject, jint target, jint button) {
  int stolen = -1;
  if (g) bindings_set_pad(g, target, button, &stolen);
  return JStr(env, stolen >= 0 ? bindings_target_label(stolen) : "");
}
FN(void, bindingClear)(JNIEnv*, jobject, jint target) { if (g) bindings_clear(g, target); }
FN(void, bindingsReset)(JNIEnv*, jobject) { if (g) bindings_reset_defaults(g); }
FN(jstring, padInputName)(JNIEnv* env, jobject, jint id) {
  char name[64] = "";
  apple2session_pad_input_name(id, name, sizeof name);
  return JStr(env, name);
}

/* ---- gamepads ---------------------------------------------------------------------- */

FN(void, padAdded)(JNIEnv* env, jobject, jint device, jstring name, jstring descriptor, jboolean mapped) {
  android_pads::Added(device, Str(env, name), Str(env, descriptor), mapped);
}
FN(void, padRemoved)(JNIEnv*, jobject, jint device) { android_pads::Removed(device); }
FN(void, padButton)(JNIEnv*, jobject, jint device, jint button, jboolean down) {
  android_pads::Button(device, button, down);
}
FN(void, padAxes)(JNIEnv* env, jobject, jint device, jfloatArray axes) {
  float v[8] = {};
  env->GetFloatArrayRegion(axes, 0, 8, v);
  android_pads::Axes(device, v);
}
FN(void, padsRelease)(JNIEnv*, jobject) { android_pads::ReleaseAll(); }

FN(jint, padCount)(JNIEnv*, jobject) { const Machine m; return m ? apple2session_gamepad_count(g) : 0; }
FN(jstring, padName)(JNIEnv* env, jobject, jint i) {
  char name[128] = "";
  if (const Machine m; m) apple2session_gamepad_name(g, i, name, sizeof name);
  return JStr(env, name);
}
FN(void, padAssign)(JNIEnv*, jobject, jint i, jint port) { if (const Machine m; m) apple2session_gamepad_assign(g, i, port); }
FN(jint, padAssignment)(JNIEnv*, jobject, jint i) { const Machine m; return m ? apple2session_gamepad_assignment(g, i) : -1; }
FN(jint, padPort)(JNIEnv*, jobject, jint i) { const Machine m; return m ? apple2session_gamepad_effective_port(g, i) : -1; }
FN(jstring, padEvent)(JNIEnv* env, jobject) {
  char text[160] = "";
  if (g) apple2session_gamepad_last_event(g, text, sizeof text);
  return JStr(env, text);
}
FN(void, captureBegin)(JNIEnv*, jobject, jboolean axis) {
  if (const Machine m; m) (axis ? apple2session_gamepad_capture_begin_axis : apple2session_gamepad_capture_begin)(g);
}
FN(void, captureCancel)(JNIEnv*, jobject) { if (const Machine m; m) apple2session_gamepad_capture_cancel(g); }
/* The captured input, or -2 while there is none. */
FN(jint, capturePoll)(JNIEnv*, jobject) {
  int id = -2;
  if (const Machine m; m && !apple2session_gamepad_capture_poll(g, &id)) id = -2;
  return id;
}
/* The system actions that a key, a cap or a pad's button asked for: bit n is
 * apple2session_sysaction n. */
FN(jint, takeSysactions)(JNIEnv*, jobject) { return g ? static_cast<jint>(apple2session_sysaction_take(g)) : 0; }

/* ---- FujiNet -------------------------------------------------------------------------- */

FN(jboolean, fujinetRunning)(JNIEnv*, jobject) { return B(g && apple2session_fujinet_running(g)); }
FN(jboolean, fujinetExternal)(JNIEnv*, jobject) { return B(g && apple2session_fujinet_external(g)); }
FN(jstring, fujinetEndpoint)(JNIEnv* env, jobject) { return JStr(env, g ? apple2session_slip_endpoint(g) : ""); }
FN(jstring, webUiUrl)(JNIEnv* env, jobject) { return JStr(env, g ? apple2session_fujinet_webui_url(g) : ""); }
FN(jstring, fujinetLog)(JNIEnv* env, jobject) {
  std::vector<char> text(256 * 1024);
  if (g) apple2session_fujinet_copy_log(g, text.data(), static_cast<int>(text.size()));
  return JStr(env, text.data());
}
FN(jboolean, fujinetRestart)(JNIEnv*, jobject) {
  const std::shared_lock lock(g_machine);
  return B(g && apple2session_fujinet_restart(g) == 0);
}
/* FujiNet's own web page restarts it by ending it. */
FN(jboolean, fujinetEnded)(JNIEnv*, jobject) { const Machine m; return B(m && apple2session_fujinet_ended(g)); }
FN(jboolean, validHostPort)(JNIEnv* env, jobject, jstring text) {
  char host[80];
  int port;
  return B(apple2session_parse_hostport(Str(env, text).c_str(), host, sizeof host, &port) == 0);
}
