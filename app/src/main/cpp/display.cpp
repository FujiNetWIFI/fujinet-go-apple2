/*
 * display -- see the header.
 *
 * Copyright (C) 2026 Thomas Cherryhomes
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#include "display.h"

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <android/choreographer.h>
#include <android/log.h>
#include <android/looper.h>
#include <dlfcn.h>
#include <pthread.h>
#include <sys/resource.h>
#include <sys/system_properties.h>
#include <time.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdlib>
#include <condition_variable>
#include <cstdio>
#include <mutex>
#include <array>
#include <thread>
#include <utility>
#include <vector>

#include "apple2crt.h"
#include "apple2session.h"
#include "audio_android.h"
#include "pacer.h"
#include "platform.h"

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "apple2", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "apple2", __VA_ARGS__)

namespace display {
namespace {

int64_t NowNs(clockid_t clock = CLOCK_MONOTONIC) {
  timespec ts{};
  clock_gettime(clock, &ts);
  return ts.tv_sec * 1'000'000'000LL + ts.tv_nsec;
}

template <class Fn>
Fn Symbol(const char* name) { return reinterpret_cast<Fn>(dlsym(RTLD_DEFAULT, name)); }

apple2session* g_session = nullptr;

/* ---- the performance hint (ADPF, API 33) ----------------------------------- */

class PerfHint {
 public:
  void Start(std::vector<int32_t> tids, int64_t target_ns) {
    Stop();
    const auto manager = Symbol<void* (*)()>("APerformanceHint_getManager");
    const auto create = Symbol<void* (*)(void*, const int32_t*, size_t, int64_t)>("APerformanceHint_createSession");
    report_ = Symbol<int (*)(void*, int64_t)>("APerformanceHint_reportActualWorkDuration");
    close_ = Symbol<void (*)(void*)>("APerformanceHint_closeSession");
    if (!manager || !create || !report_ || !close_) return;
    if (void* m = manager()) session_ = create(m, tids.data(), tids.size(), target_ns);
    LOGI("performance hint: %s", session_ ? "on" : "not offered");
  }
  void Report(int64_t ns) { if (session_ && ns > 0) report_(session_, ns); }
  void Stop() { if (session_) close_(session_); session_ = nullptr; }

 private:
  void* session_ = nullptr;
  int (*report_)(void*, int64_t) = nullptr;
  void (*close_)(void*) = nullptr;
};

/* ---- shared state ----------------------------------------------------------- */

std::mutex g_mutex;
std::condition_variable g_wake;       // the render thread
std::condition_variable g_done;       // SetWindow(nullptr)
ANativeWindow* g_window = nullptr;    // wanted
bool g_window_changed = false;
bool g_rendering = false;             // the render thread is there to answer
int g_width = 0, g_height = 0;
bool g_smooth = false, g_tv_aspect = true, g_monitor = true;
// Draws still owed beside new frames. A new size takes a few: the first swap can
// still have a buffer of the old one, which Android drops, and a still picture
// would stay black.
constexpr int kResizeDraws = 3;

int g_redraw = 0;
bool g_rate_changed = false;           // the machine's
bool g_frame_ready = false;
bool g_visible = true;
std::string* g_check = nullptr;        // CheckMonitor waits for this
std::atomic<pid_t> g_render_tid{0};

std::atomic<int64_t> g_tick_ns{0};    // the last tick given to the machine
std::atomic<double> g_panel_hz{0.0};
std::atomic<int> g_divider{0};        // 0: the wall clock paces
std::atomic<double> g_machine_hz{60.0};
fngo::Pacer g_pacer;

struct Counters {
  std::atomic<uint32_t> ticks{0}, late_ticks{0}, relocks{0};
  std::atomic<int64_t> tick_delay_max{0};     // the display's time to ours
  std::atomic<uint32_t> frames{0}, published{0}, drawn{0};
  std::atomic<uint32_t> long_gaps{0};         // frames over 1.5 frames apart
  std::atomic<int64_t> gap_max{0};
  std::atomic<int64_t> work_sum{0}, work_max{0};     // machine CPU per frame
  std::atomic<int64_t> latency_sum{0}, latency_max{0}; // tick to swapped
} g_count;

void Max(std::atomic<int64_t>& a, int64_t v) {
  if (v > a.load(std::memory_order_relaxed)) a.store(v, std::memory_order_relaxed);
}

/* ---- the machine thread's side ------------------------------------------------ */

PerfHint g_hint;                      // machine thread, or no machine running

// The end of every machine frame's work, whether the picture changed or not:
// the numbers, then the wait for the next frame's turn. Every power cycle is a
// machine thread of its own.
void FrameDone(long frame_ns) {
  static thread_local bool first = true;
  static thread_local int64_t last_cpu, last_wall;
  const int64_t wall = NowNs(), cpu = NowNs(CLOCK_THREAD_CPUTIME_ID);
  if (first) {
    first = false;
    pthread_setname_np(pthread_self(), "apple2-machine");
    // as high as an app may go without the audio class
    setpriority(PRIO_PROCESS, 0, -10);
    g_pacer.Restart();
    const double hz = 1e9 / frame_ns;
    if (std::fabs(g_machine_hz.exchange(hz) - hz) > 0.01) {      // another panel mode may suit it
      { const std::lock_guard<std::mutex> lock(g_mutex); g_rate_changed = true; g_redraw = std::max(g_redraw, 1); }
      g_wake.notify_one();
    }
    std::vector<int32_t> tids{gettid()};
    if (const pid_t render = g_render_tid.load()) tids.push_back(render);
    g_hint.Start(std::move(tids), frame_ns);
  } else {
    const int64_t gap = wall - last_wall, work = cpu - last_cpu;
    g_hint.Report(work);
    ++g_count.frames;
    g_count.work_sum += work;
    Max(g_count.work_max, work);
    Max(g_count.gap_max, gap);
    if (gap > frame_ns * 3LL / 2) ++g_count.long_gaps;
  }
  last_cpu = cpu;
  last_wall = wall;
  g_pacer.Wait(frame_ns);
}

// A picture that differs from the last one.
void OnFrame(void*) {
  ++g_count.published;
  {
    const std::lock_guard<std::mutex> lock(g_mutex);
    g_frame_ready = true;
  }
  g_wake.notify_one();
}

/* ---- the display's clock ------------------------------------------------------- */

struct Ticker {
  AChoreographer* choreographer = nullptr;
  void (*post64)(AChoreographer*, AChoreographer_frameCallback64, void*) = nullptr;
  int64_t last = 0;
  std::array<int64_t, 15> deltas{};
  size_t filled = 0;
  int disagree = 0;                   // ticks in a row that ask for another divider
  int skip = 0;

  void Post() {
    if (post64) post64(choreographer, [](int64_t t, void* p) { static_cast<Ticker*>(p)->Tick(t); }, this);
    else {
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"
      // `long` is 32 bits on armeabi-v7a: read the clock instead
      AChoreographer_postFrameCallback(choreographer, [](long, void* p) {
        static_cast<Ticker*>(p)->Tick(NowNs());
      }, this);
#pragma clang diagnostic pop
    }
  }

  void Tick(int64_t now) {
    {
      const std::lock_guard<std::mutex> lock(g_mutex);
      if (!g_visible || !g_window) { last = 0; filled = 0; g_divider = 0; idle = true; return; }
    }
    Post();
    ++g_count.ticks;
    Max(g_count.tick_delay_max, NowNs() - now);
    const int64_t delta = now - last;
    const bool first = last == 0;
    last = now;
    if (first || delta <= 0 || delta > 250'000'000) { filled = 0; return; }

    // The median of the last ticks: a display's own times jump by some
    // milliseconds when it resynchronises, and a mean would follow them and
    // drop the lock for nothing.
    deltas[filled++ % deltas.size()] = delta;
    const size_t have = std::min<size_t>(filled, deltas.size());
    auto sorted = deltas;
    std::nth_element(sorted.begin(), sorted.begin() + have / 2, sorted.begin() + have);
    const double period = static_cast<double>(sorted[have / 2]);
    if (have < 5) return;
    // Vsyncs that went by without a tick are still the machine's frames.
    const int vsyncs = std::clamp(static_cast<int>(std::lround(delta / period)), 1, 4);
    if (vsyncs > 1) ++g_count.late_ticks;

    const double panel = 1e9 / period, machine = g_machine_hz.load();
    g_panel_hz = panel;
    int n = std::max(1, static_cast<int>(std::lround(panel / machine)));
    if (std::fabs(panel / n - machine) > machine * 0.03) n = 0;      // the wall clock's turn
    if (n != g_divider.load()) {
      if (g_divider.load() != 0 && ++disagree < 20) n = g_divider.load();
      else { g_divider = n; skip = 0; disagree = 0; ++g_count.relocks; }
    } else disagree = 0;
    if (n == 0) return;
    for (int v = vsyncs - 1; v >= 0; --v) {
      if (--skip > 0) continue;
      skip = n;
      const int64_t stamp = now - static_cast<int64_t>(v * period);
      g_tick_ns = stamp;
      g_pacer.Tick(stamp);
    }
  }

  std::atomic<bool> idle{true};
};
Ticker g_ticker;
ALooper* g_looper = nullptr;

/* Ask for a panel mode that is a multiple of the machine's rate. To test a
 * faster panel's every-Nth-tick path: adb shell setprop log.tag.apple2anyrate V */
void SetFrameRate(ANativeWindow* window) {
  static const bool any = [] {
    char v[PROP_VALUE_MAX] = "";
    return __system_property_get("log.tag.apple2anyrate", v) > 0 && v[0] == 'V';
  }();
  if (any) return;
  static const auto set = Symbol<int32_t (*)(ANativeWindow*, float, int8_t)>("ANativeWindow_setFrameRate");
  if (set && window) set(window, static_cast<float>(g_machine_hz.load()), 1 /* FIXED_SOURCE */);
}

void TickThread(std::condition_variable* ready, std::mutex* mutex) {
  pthread_setname_np(pthread_self(), "apple2-vsync");
  setpriority(PRIO_PROCESS, 0, -8);
  {
    const std::lock_guard<std::mutex> lock(*mutex);
    g_looper = ALooper_prepare(0);
    ALooper_acquire(g_looper);
    g_ticker.choreographer = AChoreographer_getInstance();
    g_ticker.post64 = Symbol<decltype(g_ticker.post64)>("AChoreographer_postFrameCallback64");
    ready->notify_one();
  }
  for (;;) {                                // looks first: the window may be here already
    bool run;
    {
      const std::lock_guard<std::mutex> lock(g_mutex);
      run = g_visible && g_window;
    }
    if (run && g_ticker.idle.exchange(false)) g_ticker.Post();
    ALooper_pollOnce(-1, nullptr, nullptr, nullptr);
  }
}

/* ---- the render thread ----------------------------------------------------------- */

class Renderer {
 public:
  void Run() {
    pthread_setname_np(pthread_self(), "apple2-render");
    setpriority(PRIO_PROCESS, 0, -8);
    g_render_tid = gettid();
    std::vector<uint32_t> pixels(APPLE2SESSION_FB_MAX_WIDTH * APPLE2SESSION_FB_MAX_HEIGHT);
    for (;;) {
      bool redraw, rate, check;
      ANativeWindow* release = nullptr;
      {
        std::unique_lock<std::mutex> lock(g_mutex);
        g_wake.wait(lock, [this] {
          return g_window_changed || ((g_frame_ready || g_redraw || g_check) && window_ && g_visible);
        });
        if (g_window_changed) {
          if (g_window != window_) {
            DestroySurface();
            release = window_;
            window_ = g_window;
            serial_ = 0;
          }
          g_window_changed = false;
          g_redraw = window_ ? kResizeDraws : 0;
          g_done.notify_all();
        }
        redraw = g_redraw > 0;
        if (redraw) --g_redraw;
        g_frame_ready = false;
        rate = std::exchange(g_rate_changed, false);
        check = g_check != nullptr;
        width_ = g_width;
        height_ = g_height;
        smooth_ = g_smooth;
        tv_aspect_ = g_tv_aspect;
        if (std::exchange(monitor_, g_monitor) != g_monitor) serial_ = 0;      // another texture
      }
      if (release) ANativeWindow_release(release);
      if (!window_ || !EnsureSurface()) continue;

      if (rate) SetFrameRate(window_);
      if (check) {
        const std::string result = Check();
        { const std::lock_guard<std::mutex> lock(g_mutex); *g_check = result; g_check = nullptr; }
        g_done.notify_all();
      }

      const bool fresh = apple2session_copy_frame(g_session, pixels.data(), &serial_, &picture_w_, &picture_h_) == 1;
      if (fresh) Take(pixels.data());
      if (!fresh && !redraw) continue;
      Draw();
      const int64_t tick = g_tick_ns.load();
      // An explicit time lets the compositor drop a frame that queued up behind
      // another, so one late frame does not cost a frame of lag for good.
      if (present_time_ && tick) present_time_(display_, surface_, tick);
      if (!eglSwapBuffers(display_, surface_)) {
        LOGE("eglSwapBuffers: 0x%x", eglGetError());
        DestroySurface();
        continue;
      }
      if (fresh) {
        ++g_count.drawn;
        const int64_t took = NowNs() - tick;
        if (tick && took < 100'000'000) {
          g_count.latency_sum += took;
          Max(g_count.latency_max, took);
        }
      }
    }
  }

 private:
  ANativeWindow* window_ = nullptr;
  EGLDisplay display_ = EGL_NO_DISPLAY;
  EGLContext context_ = EGL_NO_CONTEXT;
  EGLSurface surface_ = EGL_NO_SURFACE;
  EGLConfig config_ = nullptr;
  PFNEGLPRESENTATIONTIMEANDROIDPROC present_time_ = nullptr;
  GLuint program_ = 0, texture_ = 0, glass_ = 0;
  GLint u_size_ = -1, u_scale_ = -1, u_sharp_ = -1, u_spot_ = -1, u_triads_ = -1;
  apple2crt* crt_ = nullptr;
  bool beam_ = false;                 // the texture holds the beam's picture
  int picture_w_ = 0, picture_h_ = 0; // the machine's
  uint64_t serial_ = 0;
  int columns_ = 0, lines_ = 0;       // the texture's
  int width_ = 0, height_ = 0;
  bool smooth_ = false, tv_aspect_ = true, monitor_ = true;

  void DestroySurface() {
    if (surface_ == EGL_NO_SURFACE) return;
    eglMakeCurrent(display_, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroySurface(display_, surface_);
    surface_ = EGL_NO_SURFACE;
  }

  bool EnsureSurface() {
    if (surface_ != EGL_NO_SURFACE) return true;
    if (display_ == EGL_NO_DISPLAY) {
      display_ = eglGetDisplay(EGL_DEFAULT_DISPLAY);
      eglInitialize(display_, nullptr, nullptr);
      const EGLint attribs[] = {EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_NONE};
      EGLint n = 0;
      if (!eglChooseConfig(display_, attribs, &config_, 1, &n) || n < 1) {
        LOGE("no EGL config");
        display_ = EGL_NO_DISPLAY;
        return false;
      }
      present_time_ = reinterpret_cast<PFNEGLPRESENTATIONTIMEANDROIDPROC>(eglGetProcAddress("eglPresentationTimeANDROID"));
    }
    surface_ = eglCreateWindowSurface(display_, config_, window_, nullptr);
    if (surface_ == EGL_NO_SURFACE) {
      LOGE("eglCreateWindowSurface: 0x%x", eglGetError());
      return false;
    }
    if (context_ != EGL_NO_CONTEXT && !eglMakeCurrent(display_, surface_, surface_, context_)) {
      eglDestroyContext(display_, context_);         // the driver lost it
      context_ = EGL_NO_CONTEXT;
    }
    if (context_ == EGL_NO_CONTEXT) {
      const EGLint attribs[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
      context_ = eglCreateContext(display_, config_, EGL_NO_CONTEXT, attribs);
      if (context_ == EGL_NO_CONTEXT || !eglMakeCurrent(display_, surface_, surface_, context_)) {
        LOGE("no GL context: 0x%x", eglGetError());
        DestroySurface();
        return false;
      }
      BuildGl();
    }
    eglSwapInterval(display_, 1);
    SetFrameRate(window_);
    return true;
  }

  static GLuint Shader(GLenum type, const char* source) {
    const GLuint sh = glCreateShader(type);
    glShaderSource(sh, 1, &source, nullptr);
    glCompileShader(sh);
    GLint ok = 0;
    glGetShaderiv(sh, GL_COMPILE_STATUS, &ok);
    if (!ok) {
      char log[512] = "";
      glGetShaderInfoLog(sh, sizeof log, nullptr, log);
      LOGE("shader: %s", log);
    }
    return sh;
  }

  // apple2crt_shade() in core/src/crt.c has the explanations, and must stay the
  // same as this; the beam's XRGB8888 is uploaded as RGBA bytes.
  static constexpr const char* kGlass = R"(#version 300 es
precision highp float;
in vec2 v_uv;
out vec4 color;
uniform vec4 spot;    // lines, k, gain, mask
uniform vec4 triads;  // periods across, down
uniform sampler2D tex;
vec3 toLinear(vec3 v) {
  return mix(v / 12.92, pow((v + 0.055) / 1.055, vec3(2.4)), step(0.04045, v));
}
vec3 toSrgb(vec3 l) {
  return mix(l * 12.92, 1.055 * pow(l, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, l));
}
void main() {
  float line = v_uv.y * spot.x;
  float first = floor(line - 0.5) - 1.0;
  vec3 l = vec3(0.0);
  for (int i = 0; i < 4; i++) {
    float centre = first + float(i) + 0.5;
    float d = centre - line;
    l += toLinear(texture(tex, vec2(v_uv.x, centre / spot.x)).bgr) * exp(spot.y * d * d);
  }
  l *= spot.z;
  vec3 a = 6.2831853 * (v_uv.x * triads.x + vec3(0.0, 1.0, 2.0) / 3.0);
  float b = 6.2831853 * v_uv.y * triads.y * 0.8660254;
  vec3 m = (cos(a) + 2.0 * cos(a / 2.0) * cos(b)) / 1.5;
  vec3 amp = clamp((1.0 - l) / max(2.0 * l, vec3(1e-6)), vec3(0.0), vec3(spot.w));
  color = vec4(toSrgb(clamp(l * (1.0 + amp * m), 0.0, 1.0)), 1.0);
}
)";

  void BuildGlass() {
    glass_ = glCreateProgram();
    glAttachShader(glass_, Shader(GL_VERTEX_SHADER,
        "#version 300 es\nin vec2 a_pos; out highp vec2 v_uv;\n"
        "void main() { v_uv = vec2(a_pos.x * 0.5 + 0.5, 0.5 - a_pos.y * 0.5); gl_Position = vec4(a_pos, 0.0, 1.0); }\n"));
    glAttachShader(glass_, Shader(GL_FRAGMENT_SHADER, kGlass));
    glBindAttribLocation(glass_, 0, "a_pos");
    glLinkProgram(glass_);
    GLint ok = 0;
    glGetProgramiv(glass_, GL_LINK_STATUS, &ok);
    if (!ok) {
      LOGE("no shader for the monitor: plain pixels");
      glDeleteProgram(glass_);
      glass_ = 0;
      return;
    }
    u_spot_ = glGetUniformLocation(glass_, "spot");
    u_triads_ = glGetUniformLocation(glass_, "triads");
    if (!crt_) crt_ = apple2crt_new();
  }

  // The machine's picture into the texture, by way of the monitor's beam.
  void Take(const uint32_t* pixels) {
    int bw = 0, bh = 0;
    const uint32_t* beam = monitor_ && glass_ && crt_ && apple2session_is_iigs(g_session)
                               ? apple2crt_beam(crt_, pixels, picture_w_, picture_h_, &bw, &bh) : nullptr;
    beam_ = beam != nullptr;
    if (beam_) Upload(beam, bw, bh); else Upload(pixels, picture_w_, picture_h_);
  }

  // A viewport of w by h, already set.
  void DrawGlass(int w, int h) {
    apple2crt_params p;
    apple2crt_get_params(crt_, w, h, &p);
    glUseProgram(glass_);
    glUniform4f(u_spot_, p.lines, p.k, p.gain, p.mask);
    glUniform4f(u_triads_, p.mask_x, p.mask_y, 0, 0);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
  }

  // As crt_gl_test.c on the desktop.
  std::string Check() {
    if (!glass_ || !crt_) return "FAIL: no shader";
    std::vector<uint32_t> frame(640 * 400);
    for (int y = 0; y < 400; ++y)
      for (int x = 0; x < 640; ++x)
        frame[y * 640 + x] = y < 200 ? (x & 1 ? 0x0000ffu : 0xffffffu)
                                     : (((x / 10 * 97 + y / 8 * 41) & 0xfff) * 0x1001u & 0xf0f0f0u);
    apple2crt* const mine = std::exchange(crt_, apple2crt_new());
    int bw = 0, bh = 0;
    Upload(apple2crt_beam(crt_, frame.data(), 640, 400, &bw, &bh), bw, bh);
    std::string all;
    bool bad = false;
    for (const int w : {1000, 1440, 1920}) {
      const int h = w * 3 / 4;
      GLuint fbo = 0, target = 0;
      glGenFramebuffers(1, &fbo);
      glGenRenderbuffers(1, &target);
      glBindRenderbuffer(GL_RENDERBUFFER, target);
      glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, w, h);
      glBindFramebuffer(GL_FRAMEBUFFER, fbo);
      glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, target);
      glViewport(0, 0, w, h);
      DrawGlass(w, h);
      std::vector<uint32_t> want(w * h), got(w * h);
      glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, got.data());
      glBindFramebuffer(GL_FRAMEBUFFER, 0);
      glDeleteFramebuffers(1, &fbo);
      glDeleteRenderbuffers(1, &target);
      apple2crt_shade(crt_, want.data(), w, h);
      int worst = 0;
      double sum = 0;
      for (int y = 0; y < h; ++y)
        for (int x = 0; x < w; ++x)
          for (int c = 0; c < 3; ++c) {          // read bottom up, red first
            const int d = std::abs(static_cast<int>(got[(h - 1 - y) * w + x] >> (8 * c) & 0xff) -
                                   static_cast<int>(want[y * w + x] >> (16 - 8 * c) & 0xff));
            worst = std::max(worst, d);
            sum += d;
          }
      sum /= 3.0 * w * h;
      char line[96];
      std::snprintf(line, sizeof line, " %dx%d worst %d mean %.3f;", w, h, worst, sum);
      all += line;
      if (worst > 6 || sum > 0.5) bad = true;
    }
    apple2crt_free(std::exchange(crt_, mine));
    serial_ = 0;
    return (bad ? "FAIL:" : "ok:") + all;
  }

  void BuildGl() {
    // Crisp pixels without uneven ones: linear filtering squeezed into the one
    // screen pixel where two texels meet. Smooth scaling is plain linear.
    program_ = glCreateProgram();
    glAttachShader(program_, Shader(GL_VERTEX_SHADER,
        "attribute vec2 a_pos; varying highp vec2 v_uv;\n"
        "void main() { v_uv = vec2(a_pos.x * 0.5 + 0.5, 0.5 - a_pos.y * 0.5); gl_Position = vec4(a_pos, 0.0, 1.0); }\n"));
    glAttachShader(program_, Shader(GL_FRAGMENT_SHADER,
        "precision highp float; varying highp vec2 v_uv; uniform sampler2D u_tex;\n"
        "uniform vec2 u_size; uniform vec2 u_scale; uniform float u_sharp;\n"
        "void main() {\n"
        "  vec2 t = v_uv * u_size;\n"
        "  vec2 edge = floor(t - 0.5) + 0.5;\n"
        "  vec2 f = t - edge;\n"
        "  vec2 s = clamp((f - 0.5) * u_scale + 0.5, 0.0, 1.0);\n"
        "  gl_FragColor = vec4(texture2D(u_tex, (edge + mix(f, s, u_sharp)) / u_size).bgr, 1.0);\n"
        "}\n"));
    glBindAttribLocation(program_, 0, "a_pos");
    glLinkProgram(program_);
    u_size_ = glGetUniformLocation(program_, "u_size");
    u_scale_ = glGetUniformLocation(program_, "u_scale");
    u_sharp_ = glGetUniformLocation(program_, "u_sharp");
    glGenTextures(1, &texture_);
    glBindTexture(GL_TEXTURE_2D, texture_);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    static const GLfloat quad[] = {-1, -1, 1, -1, -1, 1, 1, 1};
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, quad);
    glEnableVertexAttribArray(0);
    glDisable(GL_DITHER);
    glClearColor(0, 0, 0, 1);
    columns_ = lines_ = 0;
    serial_ = 0;
    BuildGlass();
    LOGI("GL: %s", reinterpret_cast<const char*>(glGetString(GL_RENDERER)));
  }

  void Upload(const uint32_t* pixels, int columns, int lines) {
    if (columns != columns_ || lines != lines_) {
      glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, columns, lines, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
      columns_ = columns;
      lines_ = lines;
    } else {
      glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, columns, lines, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
    }
  }

  void Draw() {
    EGLint sw = width_, sh = height_;
    eglQuerySurface(display_, surface_, EGL_WIDTH, &sw);
    eglQuerySurface(display_, surface_, EGL_HEIGHT, &sh);
    glViewport(0, 0, sw, sh);
    glClear(GL_COLOR_BUFFER_BIT);
    if (lines_ <= 0) return;
    const double want = tv_aspect_ ? 4.0 / 3.0 : static_cast<double>(picture_w_) / picture_h_;
    double w = sw, h = sh;
    if (w / h > want) w = h * want; else h = w / want;
    const int vw = static_cast<int>(std::lround(w)), vh = static_cast<int>(std::lround(h));
    glViewport((sw - vw) / 2, (sh - vh) / 2, vw, vh);
    if (beam_) { DrawGlass(vw, vh); return; }
    glUseProgram(program_);
    glUniform2f(u_size_, static_cast<float>(columns_), static_cast<float>(lines_));
    glUniform2f(u_scale_, std::max(1.f, static_cast<float>(vw) / columns_),
                std::max(1.f, static_cast<float>(vh) / lines_));
    glUniform1f(u_sharp_, smooth_ ? 0.f : 1.f);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
  }
};

void WakeAll() {
  g_wake.notify_all();
  if (g_looper) ALooper_wake(g_looper);
}

}  // namespace

void Start(apple2session* s) {
  if (g_session) return;
  g_session = s;
  std::mutex mutex;
  std::condition_variable ready;
  std::unique_lock<std::mutex> lock(mutex);
  std::thread(TickThread, &ready, &mutex).detach();
  ready.wait(lock, [] { return g_looper != nullptr; });
  { const std::lock_guard<std::mutex> state(g_mutex); g_rendering = true; }
  std::thread([] { static Renderer renderer; renderer.Run(); }).detach();
}

void SetWindow(ANativeWindow* window) {
  {
    std::unique_lock<std::mutex> lock(g_mutex);
    if (window && window == g_window) {      // the same one again, one reference too many
      g_redraw = std::max(g_redraw, 1);
      lock.unlock();
      ANativeWindow_release(window);
      g_wake.notify_all();
      return;
    }
    if (!g_rendering) {
      // The surface often comes before the session, whose start needs the very
      // thread that is here: leave the window for the renderer to find.
      if (g_window) ANativeWindow_release(g_window);
      g_window = window;
      g_window_changed = true;
      return;
    }
    g_window = window;
    g_window_changed = true;
    g_wake.notify_all();
    g_done.wait(lock, [] { return !g_window_changed; });
  }
  WakeAll();
}

void SetSize(int width, int height) {
  { const std::lock_guard<std::mutex> lock(g_mutex); g_width = width; g_height = height; g_redraw = kResizeDraws; }
  g_wake.notify_all();
}

void SetOptions(bool smooth, bool tv_aspect, bool monitor) {
  { const std::lock_guard<std::mutex> lock(g_mutex); g_smooth = smooth; g_tv_aspect = tv_aspect; g_monitor = monitor; g_redraw = std::max(g_redraw, 1); }
  g_wake.notify_all();
}

void SetVisible(bool visible) {
  { const std::lock_guard<std::mutex> lock(g_mutex); g_visible = visible; g_redraw = std::max(g_redraw, 1); }
  WakeAll();
}

void MachineStarting() {
  static const apple2_platform platform{AudioPush, FrameDone};
  apple2_set_platform(&platform);
  apple2session_set_frame_callback(g_session, OnFrame, nullptr);
}

void MachineStopped() { g_hint.Stop(); }

std::string CheckMonitor() {
  std::string result;
  std::unique_lock<std::mutex> lock(g_mutex);
  g_check = &result;
  g_wake.notify_all();
  if (!g_done.wait_for(lock, std::chrono::seconds(60), [] { return !g_check; })) { g_check = nullptr; return "FAIL: no answer"; }
  return result;
}

std::string Report() {
  const auto take = [](auto& c) { return c.exchange(0); };
  static uint64_t last_frames = 0;
  static int64_t last_time = 0;
  const uint64_t frames = apple2session_frame_count(g_session);
  const int64_t now = NowNs();
  const double secs = last_time ? (now - last_time) / 1e9 : 0.0;
  const double rate = secs > 0 && frames >= last_frames ? (frames - last_frames) / secs : 0.0;
  last_frames = frames;
  last_time = now;

  const uint32_t published = take(g_count.published), drawn = take(g_count.drawn);
  const uint32_t made = take(g_count.frames);
  const double work = made ? take(g_count.work_sum) / 1e6 / made : 0.0;
  const double lat = drawn ? take(g_count.latency_sum) / 1e6 / drawn : 0.0;
  const AudioDeviceStats au = AudioDeviceStatsNow();
  char line[640];
  std::snprintf(line, sizeof line,
      "secs=%.1f machine=%.2f panel=%.2f divider=%d ticks=%u late=%u relocks=%u tickdelay=%.1f published=%u drawn=%u longgaps=%u gapmax=%.1f "
      "work=%.2f workmax=%.2f swap=%.2f swapmax=%.2f "
      "rate=%d burst=%d buffer=%d lowlat=%d excl=%d xruns=%u underruns=%u trims=%u margin=%.1f target=%.1f corr=%.4f level=%.3f mhz=%.2f",
      secs, rate, g_panel_hz.load(), g_divider.load(), take(g_count.ticks), take(g_count.late_ticks), take(g_count.relocks),
      take(g_count.tick_delay_max) / 1e6,
      published, drawn, take(g_count.long_gaps), take(g_count.gap_max) / 1e6, work,
      take(g_count.work_max) / 1e6, lat, take(g_count.latency_max) / 1e6,
      au.rate, au.burst, au.buffer, au.lowLatency, au.exclusive, au.xruns,
      au.underruns, au.trims, au.margin, au.target, au.correction, au.level, apple2session_iigs_mhz(g_session));
  return line;
}

}  // namespace display
