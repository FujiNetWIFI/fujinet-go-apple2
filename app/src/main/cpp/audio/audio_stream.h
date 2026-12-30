/*
 * audio_stream -- turns the console's sample stream into the audio device's.
 *
 * The core makes 44100 samples a second of its own time in bursts of one
 * frame, and it follows the display's clock, or the wall clock; the device
 * pulls at its own rate, on its own crystal. So the resampler's ratio is
 * steered:
 *
 *   - Each time the device asks, the samples in hand are measured. The lowest
 *     such level over a quarter of a second is the real safety margin,
 *     whatever the bursts look like.
 *   - The ratio is nudged by at most 0.5% (nobody hears that) to hold the
 *     margin at its target. A slow integral term learns a small lasting
 *     difference; one too big for that, such as a machine locked to
 *     a panel a little off its own rate, shows as a steady slope and is taken in one step.
 *   - An underrun fades out, not clicks, and raises the target; a quiet
 *     stretch lowers it again. So latency is as low as the phone allows.
 *
 * No locks, no allocation after construction, no emulator: the queue is a
 * template parameter so the host test can drive it.
 *
 * Copyright (C) 2026 Thomas Cherryhomes
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>

namespace fngo {

struct AudioStreamStats {
  std::atomic<uint32_t> underruns{0};
  std::atomic<uint32_t> trims{0};         // times a backlog was thrown away
  std::atomic<float> marginMs{0.f};       // the last window's lowest level
  std::atomic<float> targetMs{0.f};
  std::atomic<float> correction{0.f};     // the ratio's steering, e.g. 0.001
};

/* What the machine writes and the device reads: one writer, one reader, no
 * locks. The reader takes fragments and keeps the last one until the next. */
class SampleQueue {
 public:
  static constexpr uint32_t SIZE = 16384, FRAGMENT = 32;     // a third of a second, in stereo frames

  void push(const int16_t* in, uint32_t n) {
    const uint32_t w = write_.load(std::memory_order_relaxed);
    if (n > SIZE - (w - read_.load(std::memory_order_acquire))) return;    // nobody is listening
    for (uint32_t i = 0; i < 2 * n; ++i) ring_[(2 * w + i) % (2 * SIZE)] = in[i];
    write_.store(w + n, std::memory_order_release);
  }

  // the reader's side
  bool isStereo() const { return true; }
  uint32_t fragmentSize() const { return FRAGMENT; }
  uint32_t size() const {
    return (write_.load(std::memory_order_acquire) - read_.load(std::memory_order_relaxed)) / FRAGMENT - (held_ ? 1 : 0);
  }
  int16_t* dequeue(int16_t*) {
    if (size() == 0) return nullptr;                 // the held one stays held
    uint32_t r = read_.load(std::memory_order_relaxed);
    if (held_) read_.store(r += FRAGMENT, std::memory_order_release);
    held_ = true;
    return ring_ + 2 * (r % SIZE);
  }
  void drop() {
    read_.store(write_.load(std::memory_order_acquire) / FRAGMENT * FRAGMENT, std::memory_order_release);
    held_ = false;
  }

 private:
  int16_t ring_[2 * SIZE] = {};
  std::atomic<uint32_t> write_{0}, read_{0};
  bool held_ = false;
};

template <class Queue>
class AudioStream {
 public:
  static constexpr int TAPS = 24;
  static constexpr int PHASES = 256;
  static constexpr double MAX_STEER = 0.005;
  static constexpr double MAX_LEARNED = 0.08;   // as far as the display lock goes
  static constexpr double MIN_TARGET_S = 0.003;
  static constexpr double MAX_TARGET_S = 0.045;
  static constexpr double WINDOW_S = 0.25;

  AudioStream() { buildKernel(); }

  /* A new machine, or a new device rate. */
  void open(Queue* queue, uint32_t inRate) {
    queue_ = queue;
    inRate_ = inRate ? inRate : 48000;
    stereoIn_ = queue && queue->isStereo();
    fragment_ = nullptr;
    index_ = 0;
    std::memset(history_, 0, sizeof history_);
    histPos_ = 0;
    phase_ = 0.0;
    hpX_[0] = hpX_[1] = hpY_[0] = hpY_[1] = 0.f;
    // 10 Hz: the sound chips only ever swing upward from zero.
    hpA_ = static_cast<float>(1.0 / (1.0 + 2.0 * M_PI * 10.0 / inRate_));
    learned_ = 0.0;
    steer_ = 0.0;
    if (targetS_ <= 0.0) targetS_ = START_TARGET_S;
    priming_ = true;
    fade_ = 0.f;
    slopes_ = 0;
    resetSlope();
    resetWindow();
  }

  void close() { queue_ = nullptr; fragment_ = nullptr; }

  /* `frames` stereo frames at outRate. True if anything but silence. */
  bool pull(float* out, uint32_t frames, uint32_t outRate, float gain) {
    if (!queue_ || !outRate) { std::memset(out, 0, sizeof(float) * 2 * frames); return false; }
    const double burstS = static_cast<double>(frames) / outRate;
    if (priming_) {
      // enough for this burst, the margin, and the wait for the next frame
      if (levelS() < burstS + targetS_ + 1.0 / 60.0) {
        return fadeOut(out, frames, gain, outRate);
      }
      priming_ = false;
      resetWindow();
    }
    trimBacklog(burstS);

    const double step = static_cast<double>(inRate_) / outRate * (1.0 + learned_ + steer_);
    for (uint32_t i = 0; i < frames; ++i) {
      phase_ += step;
      while (phase_ >= 1.0) {
        phase_ -= 1.0;
        if (!shiftIn()) {
          // Out of samples: fade what is in hand to nothing, then prime again.
          phase_ = 0.0;
          tail_ = fade_;
          fade_ = 0.f;
          fadeOut(out + 2 * i, frames - i, gain, outRate);
          underrun();
          return true;
        }
      }
      float l, r;
      convolve(static_cast<float>(phase_), l, r);
      if (fade_ < 1.f) fade_ = std::min(1.f, fade_ + 1.f / (0.005f * outRate));
      out[2 * i] = l * gain * fade_;
      out[2 * i + 1] = r * gain * fade_;
    }
    steer(burstS);
    return true;
  }

  const AudioStreamStats& stats() const { return stats_; }

  double levelS() const {
    if (!queue_) return 0.0;
    uint32_t n = queue_->size() * queue_->fragmentSize();
    if (fragment_) n += queue_->fragmentSize() - index_;
    return static_cast<double>(n) / inRate_;
  }

 private:
  static constexpr double START_TARGET_S = 0.006;

  Queue* queue_ = nullptr;
  uint32_t inRate_ = 48000;
  bool stereoIn_ = false;
  int16_t* fragment_ = nullptr;
  uint32_t index_ = 0;

  // history: written twice so a convolution is one straight run
  float history_[2][TAPS * 2] = {};
  int histPos_ = 0;
  double phase_ = 0.0;
  float kernel_[PHASES + 1][TAPS];
  float hpX_[2] = {}, hpY_[2] = {}, hpA_ = 0.998f;

  double targetS_ = 0.0, floorS_ = MIN_TARGET_S;
  double learned_ = 0.0, steer_ = 0.0;
  static constexpr int SLOPES = 5;
  double slope_[SLOPES] = {}, previousMin_ = -1.0;
  int slopes_ = 0;
  double windowLeft_ = 0.0, windowMin_ = 1.0, quietS_ = 0.0;
  bool priming_ = true;
  float fade_ = 0.f, tail_ = 0.f;
  float last_[2] = {};
  AudioStreamStats stats_;

  static double bessel(double x) {
    double sum = 1.0, term = 1.0;
    for (int k = 1; k < 24; ++k) { term *= (x / (2.0 * k)) * (x / (2.0 * k)); sum += term; }
    return sum;
  }

  void buildKernel() {
    // Kaiser-windowed sinc a little under the stream's own Nyquist; each
    // phase normalised to unity so a level never ripples with the phase.
    const double cutoff = 0.92, beta = 7.0;
    for (int p = 0; p <= PHASES; ++p) {
      const double frac = static_cast<double>(p) / PHASES;
      double sum = 0.0, row[TAPS];
      for (int t = 0; t < TAPS; ++t) {
        const double x = t - (TAPS / 2 - 1) - frac;
        const double a = M_PI * x * cutoff;
        const double w = x / (TAPS / 2);
        const double win = std::fabs(w) >= 1.0 ? 0.0 : bessel(beta * std::sqrt(1.0 - w * w)) / bessel(beta);
        row[t] = (std::fabs(x) < 1e-9 ? 1.0 : std::sin(a) / a) * win;
        sum += row[t];
      }
      // 0.75: headroom for the filter's overshoot
      for (int t = 0; t < TAPS; ++t) kernel_[p][t] = static_cast<float>(row[t] / sum * 0.75);
    }
  }

  bool shiftIn() {
    if (!fragment_ || index_ >= queue_->fragmentSize()) {
      int16_t* next = queue_->dequeue(fragment_);
      if (!next) return false;          // fragment_ stays ours
      fragment_ = next;
      index_ = 0;
    }
    float in[2];
    if (stereoIn_) {
      in[0] = fragment_[2 * index_] * (1.f / 32767.f);
      in[1] = fragment_[2 * index_ + 1] * (1.f / 32767.f);
    } else {
      in[0] = in[1] = fragment_[index_] * (1.f / 32767.f);
    }
    ++index_;
    for (int c = 0; c < 2; ++c) {
      const float y = hpA_ * (hpY_[c] + in[c] - hpX_[c]);
      hpX_[c] = in[c];
      hpY_[c] = std::fabs(y) < 1e-12f ? 0.f : y;
      history_[c][histPos_] = history_[c][histPos_ + TAPS] = hpY_[c];
    }
    histPos_ = (histPos_ + 1) % TAPS;
    return true;
  }

  void convolve(float phase, float& l, float& r) {
    const float pos = phase * PHASES;
    const int p = std::min(static_cast<int>(pos), PHASES - 1);
    const float f = pos - p;
    const float *a = kernel_[p], *b = kernel_[p + 1];
    const float *hl = history_[0] + histPos_, *hr = history_[1] + histPos_;
    float suml = 0.f, sumr = 0.f;
    for (int t = 0; t < TAPS; ++t) {
      const float k = a[t] + (b[t] - a[t]) * f;
      suml += hl[t] * k;
      sumr += hr[t] * k;
    }
    l = last_[0] = suml;
    r = last_[1] = sumr;
  }

  /* The last sample, dying away; it may take several of the device's bursts. */
  bool fadeOut(float* out, uint32_t frames, float gain, uint32_t outRate) {
    if (tail_ < 1e-4f) {
      std::memset(out, 0, sizeof(float) * 2 * frames);
      return false;
    }
    const float decay = std::exp(-1.f / (0.002f * outRate));
    for (uint32_t i = 0; i < frames; ++i) {
      tail_ *= decay;
      out[2 * i] = last_[0] * gain * tail_;
      out[2 * i + 1] = last_[1] * gain * tail_;
    }
    return true;
  }

  void underrun() {
    stats_.underruns.fetch_add(1, std::memory_order_relaxed);
    floorS_ = std::min(MAX_TARGET_S, targetS_ + 0.001);   // what failed is not tried again
    targetS_ = std::min(MAX_TARGET_S, targetS_ + 0.004);
    quietS_ = 0.0;
    priming_ = true;
    resetSlope();
  }

  void resetWindow() { windowLeft_ = WINDOW_S; windowMin_ = 1.0; }
  void resetSlope() { previousMin_ = -1.0; }

  void trimBacklog(double burstS) {
    // After a stall the machine may have run ahead; 0.5% would take minutes
    // to win that back.
    const double keep = burstS + targetS_ + 2.0 / 60.0;
    if (levelS() < keep + 0.060) return;
    while (levelS() > keep) {
      int16_t* next = queue_->dequeue(fragment_);
      if (!next) break;
      fragment_ = next;
      index_ = 0;
    }
    fade_ = 0.f;
    stats_.trims.fetch_add(1, std::memory_order_relaxed);
    resetSlope();
    resetWindow();
  }

  void steer(double burstS) {
    windowMin_ = std::min(windowMin_, levelS());
    windowLeft_ -= burstS;
    if (windowLeft_ > 0.0) return;
    // The level's slope over each of the last windows; the median ignores a
    // single stall, which is a step and not a slope.
    if (previousMin_ >= 0.0 && slopes_ < SLOPES)
      slope_[slopes_++] = (windowMin_ - previousMin_) / WINDOW_S;
    previousMin_ = windowMin_;
    if (slopes_ == SLOPES) {
      double sorted[SLOPES];
      std::copy(slope_, slope_ + SLOPES, sorted);
      std::sort(sorted, sorted + SLOPES);
      if (std::fabs(sorted[SLOPES / 2]) > MAX_STEER * 1.2) {
        learned_ = std::clamp(learned_ + sorted[SLOPES / 2], -MAX_LEARNED, MAX_LEARNED);
        slopes_ = 0;
      } else {
        std::copy(slope_ + 1, slope_ + SLOPES, slope_);
        slopes_ = SLOPES - 1;
      }
    }
    const double error = windowMin_ - targetS_;    // too much in hand: play faster
    learned_ = std::clamp(learned_ + error * 0.02, -MAX_LEARNED, MAX_LEARNED);
    steer_ = std::clamp(error * 0.30, -MAX_STEER, MAX_STEER);
    quietS_ += WINDOW_S;
    if (quietS_ >= 20.0) {                         // twenty clean seconds: try less
      targetS_ = std::max(floorS_, targetS_ - 0.001);
      quietS_ = 0.0;
    }
    stats_.marginMs.store(static_cast<float>(windowMin_ * 1000.0), std::memory_order_relaxed);
    stats_.targetMs.store(static_cast<float>(targetS_ * 1000.0), std::memory_order_relaxed);
    stats_.correction.store(static_cast<float>(learned_ + steer_), std::memory_order_relaxed);
    resetWindow();
  }
};

}  // namespace fngo
