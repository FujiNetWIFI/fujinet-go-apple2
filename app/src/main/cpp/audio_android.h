/* The audio device's numbers for the performance report.
 * SPDX-License-Identifier: GPL-3.0-or-later */
#pragma once
#include <cstdint>

struct AudioDeviceStats {
  uint32_t xruns = 0;                 // the device's, all told
  uint32_t underruns = 0, trims = 0;  // the resampler's, all told
  float level = 0;                    // the loudest swing since the last look, 0 to 2
  float margin = 0, target = 0, correction = 0;
  int rate = 0, burst = 0, buffer = 0;
  bool exclusive = false, lowLatency = false;
};
AudioDeviceStats AudioDeviceStatsNow();
void AudioSetGain(float gain);          // over the volume, 0 to 1
void AudioSetVolume(int percent);
constexpr uint32_t kAudioRate = 44100;
void AudioPush(const int16_t* frames, int count);       // stereo
