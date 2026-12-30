/*
 * pacer -- when the machine's next frame is due.
 *
 * While the display's ticks come at about the machine's own rate, one tick is
 * one frame. Otherwise (a panel with no such rate, or nothing on the screen)
 * the machine goes by the wall clock, and never fast-forwards when it was held
 * up.
 *
 * Copyright (C) 2026 Thomas Cherryhomes
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#pragma once

#include <time.h>

#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstdint>
#include <mutex>

namespace fngo {

class Pacer {
 public:
  /* The display's thread. `stamp` is when the display says the tick was: its
   * period is the panel's own, so a tick handed over late does not look like a
   * slower one and break the lock. */
  void Tick(int64_t stamp) {
    const int64_t now = Now();
    if (stamp <= 0) stamp = now;
    {
      const std::lock_guard<std::mutex> lock(mutex_);
      const int64_t period = stamp - stamp_;
      if (!stamp_ || period <= 0 || period > RECENT) period_ = 0;
      else period_ = period_ ? (period_ * 7 + period) / 8 : period;
      stamp_ = stamp;
      last_ = now;
      ++serial_;
    }
    ready_.notify_one();
  }

  /* The machine's thread, at the end of a frame's work. */
  void Wait(int64_t frame) {
    {
      std::unique_lock<std::mutex> lock(mutex_);
      const int64_t now = Now();
      const bool locked = last_ && now - last_ < RECENT && period_ &&
                          std::fabs(static_cast<double>(period_ - frame)) < static_cast<double>(frame) * 0.05;
      if (locked) {
        // A tick that came while the frame was still being made is owed: take it
        // now. Waiting for the next would lose a frame, and its sound, for good.
        // More than a few owed is a stall, and is let go.
        const uint64_t owed = serial_ - taken_;
        if (owed > 0 && owed <= 3) {
          ++taken_;
          next_ = now;
          return;
        }
        const uint64_t seen = serial_;
        ready_.wait_for(lock, std::chrono::nanoseconds(2 * frame), [&] { return serial_ != seen; });
        next_ = Now();
        taken_ = serial_ != seen ? seen + 1 : serial_;
        if (serial_ != seen) return;
      } else {
        taken_ = serial_;
      }
    }
    next_ += frame;
    const int64_t now = Now();
    if (next_ < now - 4 * frame) next_ = now;
    if (next_ > now) {
      const timespec until{static_cast<time_t>(next_ / 1'000'000'000), static_cast<long>(next_ % 1'000'000'000)};
      clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &until, nullptr);
    }
  }

  /* Before a machine starts. */
  void Restart() { next_ = Now(); }

 private:
  static constexpr int64_t RECENT = 100'000'000;
  static int64_t Now() {
    timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return ts.tv_sec * 1'000'000'000LL + ts.tv_nsec;
  }

  std::mutex mutex_;
  std::condition_variable ready_;
  int64_t last_ = 0;        // when the last tick got here
  int64_t stamp_ = 0;       // when the display says it was
  int64_t period_ = 0;
  uint64_t serial_ = 0;     // ticks so far
  uint64_t taken_ = 0;      // the one the last frame answered
  int64_t next_ = 0;        // the wall clock's next frame; the machine's thread
};

}  // namespace fngo
