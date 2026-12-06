// Real-time STFT spectral vocal remover for Karaoke mode:
// Preserves sub-bass (< 115 Hz) and stereo instruments while deeply suppressing center-panned vocals,
// with smooth vocal-level control (0.0 = pure karaoke, 1.0 = full vocal) and click-free wet/dry fade.
#pragma once

#include <cstdint>
#include <vector>

#include "dsp.h"

namespace stage {

class KaraokeEngine {
public:
    explicit KaraokeEngine(int sampleRate);

    void setParams(bool enabled, float vocalLevel);

    // Processes interleaved stereo int16 PCM in-place/out-of-place.
    // Returns true once disabled and fully faded back to dry (safe to bypass/release).
    bool process(const int16_t* input, int16_t* output, int frames);

    void clear();

private:
    void processFrame();

    int n_;
    int hop_;
    int pos_ = 0;

    bool enabled_ = false;
    float vocalLevel_ = 0.f;
    float wet_ = 0.f;
    float wetStep_ = 0.f;

    Fft fft_;
    std::vector<float> window_;
    std::vector<float> voice_;

    std::vector<float> inL_, inR_;
    std::vector<float> accL_, accR_;
    std::vector<float> readyL_, readyR_;

    // Per-bin smoothed powers & center vocal mask
    std::vector<float> pL_, pR_, pLR_;
    std::vector<float> gMask_, smoothMask_;
    std::vector<float> re_, im_, outRe_, outIm_;

    float powerAlpha_;
    float attackAlpha_;
    float releaseAlpha_;

    // Linkwitz-Riley 4th-order crossover (2x Butterworth 2nd-order) at 115 Hz
    Biquad highL_[2], highR_[2];
    Biquad lowL_[2], lowR_[2];

    // Latency-aligned delay lines (length = n_) for sub-bass and dry crossfade reference
    std::vector<float> subDelayL_, subDelayR_;
    std::vector<float> dryDelayL_, dryDelayR_;
    int delayPos_ = 0;
};

}
