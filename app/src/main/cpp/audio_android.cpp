/*
 * audio_android -- the session's audio device (audio_start / audio_stop), on
 * Oboe's low-latency callback.
 *
 * The stream asks for AAudio's exclusive low-latency path at the device's own
 * rate; the resampler in audio_stream.h follows whatever rate that is, so nothing
 * else converts. The device buffer starts at two bursts and grows by one when
 * the device itself reports an underrun.
 *
 * Copyright (C) 2026 Thomas Cherryhomes
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#include <android/log.h>
#include <oboe/Oboe.h>

#include <algorithm>
#include <atomic>
#include <memory>
#include <mutex>

#include "audio_android.h"

#include "audio_stream.h"

extern "C" {
#include "session_internal.h"
}

namespace {

class Output : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
 public:
  bool start(apple2session* s) {
    const std::lock_guard<std::mutex> lock(mutex_);
    session_ = s;
    wanted_ = true;
    flush_ = true;
    return open();
  }

  void stop() {
    std::shared_ptr<oboe::AudioStream> old;
    {
      const std::lock_guard<std::mutex> lock(mutex_);
      wanted_ = false;
      old.swap(stream_);
    }
    if (old) { old->stop(); old->close(); }
  }

  oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* data, int32_t frames) override {
    if (flush_.exchange(false)) {
      queue_.drop();
      resampler_.open(&queue_, kAudioRate);
    }
    resampler_.pull(static_cast<float*>(data), static_cast<uint32_t>(frames),
                    static_cast<uint32_t>(stream->getSampleRate()), gain_.load() * volume_.load());
    // Oboe's LatencyTuner in small: cheap enough to do every callback.
    const auto xruns = stream->getXRunCount();
    if (xruns && xruns.value() > xruns_) {
      xruns_ = xruns.value();
      total_xruns_.fetch_add(1, std::memory_order_relaxed);
      const int32_t burst = stream->getFramesPerBurst();
      if (stream->getBufferSizeInFrames() + burst <= std::min(stream->getBufferCapacityInFrames(), burst * 8))
        stream->setBufferSizeInFrames(stream->getBufferSizeInFrames() + burst);
    }
    return oboe::DataCallbackResult::Continue;
  }

  // Headphones in or out, a Bluetooth speaker gone: open the new route. This
  // runs on a thread of Oboe's own, with the old stream already closed.
  void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result) override {
    const std::lock_guard<std::mutex> lock(mutex_);
    if (!wanted_ || (stream_ && stream_.get() != stream)) return;
    stream_.reset();
    open();
  }

  void gain(float g) { gain_ = g; }
  void volume(float v) { volume_ = v; }
  // The machine's thread: a frame's samples.
  void push(const int16_t* frames, int count) {
    if (count <= 0) return;
    for (int i = 0; i < count * 2; i++) {
      low_ = std::min<int>(low_, frames[i]);
      high_ = std::max<int>(high_, frames[i]);
    }
    level_.store(std::max(level_.load(std::memory_order_relaxed), (high_ - low_) / 32768.f), std::memory_order_relaxed);
    low_ = high_ = frames[count * 2 - 1];
    queue_.push(frames, static_cast<uint32_t>(count));
  }

  AudioDeviceStats stats() {
    const std::lock_guard<std::mutex> lock(mutex_);
    AudioDeviceStats st;
    st.xruns = total_xruns_.load();
    st.level = level_.exchange(0);
    if (!session_) return st;
    const fngo::AudioStreamStats& all = resampler_.stats();
    st.underruns = all.underruns;
    st.trims = all.trims;
    st.margin = all.marginMs;
    st.target = all.targetMs;
    st.correction = all.correction;
    if (!stream_) return st;
    st.rate = stream_->getSampleRate();
    st.burst = stream_->getFramesPerBurst();
    st.buffer = stream_->getBufferSizeInFrames();
    st.exclusive = stream_->getSharingMode() == oboe::SharingMode::Exclusive;
    st.lowLatency = stream_->getPerformanceMode() == oboe::PerformanceMode::LowLatency;
    return st;
  }

 private:
  bool open() {
    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Exclusive)
        ->setUsage(oboe::Usage::Game)
        ->setContentType(oboe::ContentType::Music)
        ->setFormat(oboe::AudioFormat::Float)
        ->setFormatConversionAllowed(true)
        ->setChannelCount(oboe::ChannelCount::Stereo)
        ->setChannelConversionAllowed(true)
        ->setDataCallback(this)
        ->setErrorCallback(this);
    oboe::Result r = builder.openStream(stream_);
    if (r != oboe::Result::OK) {
      session_set_error(session_, "audio output failed: %s", oboe::convertToText(r));
      stream_.reset();
      return false;
    }
    stream_->setBufferSizeInFrames(stream_->getFramesPerBurst() * 2);
    xruns_ = 0;
    r = stream_->requestStart();
    __android_log_print(ANDROID_LOG_INFO, "apple2", "audio: %d Hz, burst %d, buffer %d, %s, %s: %s",
                        stream_->getSampleRate(), stream_->getFramesPerBurst(),
                        stream_->getBufferSizeInFrames(),
                        oboe::convertToText(stream_->getPerformanceMode()),
                        oboe::convertToText(stream_->getSharingMode()), oboe::convertToText(r));
    return r == oboe::Result::OK;
  }

  std::mutex mutex_;
  std::shared_ptr<oboe::AudioStream> stream_;
  apple2session* session_ = nullptr;
  bool wanted_ = false;
  int32_t xruns_ = 0;
  std::atomic<float> gain_{1.0f};     // over the volume: 0 while out of sight
  std::atomic<float> volume_{0.8f};
  fngo::SampleQueue queue_;
  fngo::AudioStream<fngo::SampleQueue> resampler_;
  std::atomic<bool> flush_{true};     // a new machine: open the resampler afresh
  std::atomic<uint32_t> total_xruns_{0};
  int low_ = 0, high_ = 0;            // the machine's thread
  std::atomic<float> level_{0};
};

Output g_output;

}  // namespace

void AudioSetGain(float gain) { g_output.gain(gain); }
void AudioSetVolume(int percent) { g_output.volume(static_cast<float>(percent) / 100.f); }
void AudioPush(const int16_t* frames, int count) { g_output.push(frames, count); }
AudioDeviceStats AudioDeviceStatsNow() { return g_output.stats(); }

extern "C" int audio_start(struct apple2session* s) {
  if (s->audio) return 0;
  if (!g_output.start(s)) return -1;
  s->audio = &g_output;
  return 0;
}

extern "C" void audio_stop(struct apple2session* s) {
  if (!s->audio) return;
  g_output.stop();
  s->audio = nullptr;
}
