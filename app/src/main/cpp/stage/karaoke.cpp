#include "karaoke.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace stage {

namespace {
constexpr float CrossoverHz = 115.f;
constexpr float Tiny = 1e-12f;

int karaokeFrameSize(int fs) {
    return fs <= 50000 ? 2048 : fs <= 100000 ? 4096 : 8192;
}

inline float cosineRamp(float x) {
    float c = std::min(1.f, std::max(0.f, x));
    return 0.5f - 0.5f * std::cos(Pi * c);
}

// Smooth spectral weight covering vocal fundamental, formants, and sibilance (115 Hz - 12.5 kHz)
// while keeping sub-bass and top-end cymbal air intact.
float karaokeVoiceWeight(float f) {
    float lowIn = cosineRamp((f - 115.f) / 75.f);
    float highOut = 1.f - cosineRamp((f - 7500.f) / 5000.f);
    return lowIn * highOut;
}

// Soft limiter above 0.94 so stereo side makeup never clips harshly.
inline float softClip(float x) {
    float ax = std::fabs(x);
    if (ax <= 0.94f) return x;
    float excess = (ax - 0.94f) / 0.06f;
    float limited = 0.94f + 0.06f * std::tanh(excess);
    return x < 0.f ? -limited : limited;
}

inline int16_t floatToPcm16(float x) {
    float s = softClip(x) * 32767.f;
    if (s > 32767.f) return 32767;
    if (s < -32768.f) return -32768;
    return static_cast<int16_t>(std::lrintf(s));
}
}

KaraokeEngine::KaraokeEngine(int sampleRate)
    : n_(karaokeFrameSize(sampleRate)),
      hop_(n_ / 4),
      fft_(n_),
      window_(n_),
      voice_(n_ / 2 + 1),
      inL_(n_, 0.f),
      inR_(n_, 0.f),
      accL_(n_, 0.f),
      accR_(n_, 0.f),
      readyL_(hop_, 0.f),
      readyR_(hop_, 0.f),
      pL_(n_ / 2 + 1, 0.f),
      pR_(n_ / 2 + 1, 0.f),
      pLR_(n_ / 2 + 1, 0.f),
      gMask_(n_ / 2 + 1, 0.f),
      smoothMask_(n_ / 2 + 1, 0.f),
      re_(n_, 0.f),
      im_(n_, 0.f),
      outRe_(n_, 0.f),
      outIm_(n_, 0.f),
      subDelayL_(n_, 0.f),
      subDelayR_(n_, 0.f),
      dryDelayL_(n_, 0.f),
      dryDelayR_(n_, 0.f) {
    float fs = static_cast<float>(sampleRate);
    // sqrt(Hann) analysis and synthesis windows sum flat to 1.0 at 75% overlap (hop = n/4)
    for (int i = 0; i < n_; i++) {
        window_[i] = std::sqrt(0.5f - 0.5f * std::cos(2.f * Pi * i / n_));
    }
    for (int k = 0; k <= n_ / 2; k++) {
        voice_[k] = karaokeVoiceWeight(k * fs / n_);
    }

    float hopSec = hop_ / fs;
    powerAlpha_ = std::exp(-hopSec / 0.022f);
    attackAlpha_ = std::exp(-hopSec / 0.008f);
    releaseAlpha_ = std::exp(-hopSec / 0.038f);
    wetStep_ = 1.f / std::max(1.f, fs * 0.030f); // 30 ms click-free fade

    for (int i = 0; i < 2; i++) {
        highL_[i].highpass(fs, CrossoverHz);
        highR_[i].highpass(fs, CrossoverHz);
        lowL_[i].lowpass(fs, CrossoverHz);
        lowR_[i].lowpass(fs, CrossoverHz);
    }
}

void KaraokeEngine::setParams(bool enabled, float vocalLevel) {
    enabled_ = enabled;
    vocalLevel_ = std::min(1.f, std::max(0.f, vocalLevel));
}

bool KaraokeEngine::process(const int16_t* input, int16_t* output, int frames) {
    constexpr float invScale = 1.f / 32768.f;
    float targetWet = enabled_ ? 1.f : 0.f;

    for (int f = 0; f < frames; f++) {
        float l = input[f * 2] * invScale;
        float r = input[f * 2 + 1] * invScale;

        // Split sub-bass (< 115 Hz) from vocal/mid/high band
        float hl = highL_[1].run(highL_[0].run(l));
        float hr = highR_[1].run(highR_[0].run(r));
        float subL = lowL_[1].run(lowL_[0].run(l));
        float subR = lowR_[1].run(lowR_[0].run(r));

        inL_[n_ - hop_ + pos_] = hl;
        inR_[n_ - hop_ + pos_] = hr;

        float procL = readyL_[pos_] + subDelayL_[delayPos_];
        float procR = readyR_[pos_] + subDelayR_[delayPos_];
        float dryL = dryDelayL_[delayPos_];
        float dryR = dryDelayR_[delayPos_];

        subDelayL_[delayPos_] = subL;
        subDelayR_[delayPos_] = subR;
        dryDelayL_[delayPos_] = l;
        dryDelayR_[delayPos_] = r;
        delayPos_ = (delayPos_ + 1 == n_) ? 0 : delayPos_ + 1;

        if (++pos_ == hop_) {
            processFrame();
            pos_ = 0;
        }

        // Smooth click-free wet/dry transition
        if (wet_ < targetWet) {
            wet_ = std::min(targetWet, wet_ + wetStep_);
        } else if (wet_ > targetWet) {
            wet_ = std::max(targetWet, wet_ - wetStep_);
        }

        float outL = dryL + (procL - dryL) * wet_;
        float outR = dryR + (procR - dryR) * wet_;

        output[f * 2] = floatToPcm16(outL);
        output[f * 2 + 1] = floatToPcm16(outR);
    }

    return !enabled_ && wet_ <= 0.0001f;
}

void KaraokeEngine::processFrame() {
    const int n = n_;
    const int half = n_ / 2;

    // Pack stereo channels into one complex FFT (L in real, R in imag)
    for (int i = 0; i < n; i++) {
        float w = window_[i];
        re_[i] = inL_[i] * w;
        im_[i] = inR_[i] * w;
    }
    fft_.run(re_.data(), im_.data(), false);

    // Pass 1: estimate per-bin center vocal confidence
    for (int k = 0; k <= half; k++) {
        int j = (n - k) & (n - 1);
        float lr = (re_[k] + re_[j]) * 0.5f;
        float li = (im_[k] - im_[j]) * 0.5f;
        float rr = (im_[k] + im_[j]) * 0.5f;
        float ri = (re_[j] - re_[k]) * 0.5f;

        float instL = lr * lr + li * li;
        float instR = rr * rr + ri * ri;
        float instLR = lr * rr + li * ri;

        float a = powerAlpha_;
        pL_[k] = a * pL_[k] + (1.f - a) * instL;
        pR_[k] = a * pR_[k] + (1.f - a) * instR;
        pLR_[k] = a * pLR_[k] + (1.f - a) * instLR;

        // Blend instantaneous and smoothed covariance for snappy vocal consonant tracking
        float pl = 0.55f * instL + 0.45f * pL_[k];
        float pr = 0.55f * instR + 0.45f * pR_[k];
        float plr = 0.55f * instLR + 0.45f * pLR_[k];

        float avgP = 0.5f * (pl + pr) + Tiny;
        float corr = std::min(1.f, std::max(0.f, plr / avgP));
        float bal = std::sqrt(std::max(0.f, pl * pr)) / avgP;
        float centerScore = corr * bal;

        // Smoothstep gate: panned instruments (< 0.30) stay untouched, center vocals (~0.9-1.0) hit 1.0
        float t = std::min(1.f, std::max(0.f, (centerScore - 0.30f) / 0.62f));
        float rawMask = t * t * (3.f - 2.f * t);

        float smoothA = (rawMask > gMask_[k]) ? attackAlpha_ : releaseAlpha_;
        gMask_[k] = smoothA * gMask_[k] + (1.f - smoothA) * rawMask;
    }

    // Pass 2: 3-bin spectral smoothing to eliminate metallic/chirp artifacts
    smoothMask_[0] = gMask_[0];
    smoothMask_[half] = gMask_[half];
    for (int k = 1; k < half; k++) {
        smoothMask_[k] = 0.2f * gMask_[k - 1] + 0.6f * gMask_[k] + 0.2f * gMask_[k + 1];
    }

    // Perceptual vocal level curve: 0.0 -> pure karaoke, 0.5 -> subtle guide vocal, 1.0 -> original
    float vocalKeep = vocalLevel_ * vocalLevel_;

    // Pass 3: attenuate centered vocal spectrum while preserving stereo side instruments
    for (int k = 0; k <= half; k++) {
        int j = (n - k) & (n - 1);
        float lr = (re_[k] + re_[j]) * 0.5f;
        float li = (im_[k] - im_[j]) * 0.5f;
        float rr = (im_[k] + im_[j]) * 0.5f;
        float ri = (re_[j] - re_[k]) * 0.5f;

        float removeAmt = smoothMask_[k] * voice_[k] * (1.f - vocalKeep);
        float midGain = 1.f - removeAmt * 0.992f;
        float sideGain = 1.f + removeAmt * 0.16f;

        float mR = 0.5f * (lr + rr);
        float mI = 0.5f * (li + ri);
        float sR = 0.5f * (lr - rr);
        float sI = 0.5f * (li - ri);

        float al = mR * midGain + sR * sideGain;
        float ai = mI * midGain + sI * sideGain;
        float br = mR * midGain - sR * sideGain;
        float bi = mI * midGain - sI * sideGain;

        if (k == 0 || k == half) {
            outRe_[k] = al;
            outIm_[k] = br;
        } else {
            outRe_[k] = al - bi;
            outIm_[k] = ai + br;
            outRe_[n - k] = al + bi;
            outIm_[n - k] = br - ai;
        }
    }

    fft_.run(outRe_.data(), outIm_.data(), true);

    float gain = 0.5f / n;
    for (int i = 0; i < n; i++) {
        float w = window_[i] * gain;
        accL_[i] += outRe_[i] * w;
        accR_[i] += outIm_[i] * w;
    }

    std::memcpy(readyL_.data(), accL_.data(), hop_ * sizeof(float));
    std::memcpy(readyR_.data(), accR_.data(), hop_ * sizeof(float));
    std::memmove(accL_.data(), accL_.data() + hop_, (n - hop_) * sizeof(float));
    std::memmove(accR_.data(), accR_.data() + hop_, (n - hop_) * sizeof(float));
    std::fill(accL_.begin() + (n - hop_), accL_.end(), 0.f);
    std::fill(accR_.begin() + (n - hop_), accR_.end(), 0.f);

    std::memmove(inL_.data(), inL_.data() + hop_, (n - hop_) * sizeof(float));
    std::memmove(inR_.data(), inR_.data() + hop_, (n - hop_) * sizeof(float));
}

void KaraokeEngine::clear() {
    pos_ = 0;
    delayPos_ = 0;
    std::fill(inL_.begin(), inL_.end(), 0.f);
    std::fill(inR_.begin(), inR_.end(), 0.f);
    std::fill(accL_.begin(), accL_.end(), 0.f);
    std::fill(accR_.begin(), accR_.end(), 0.f);
    std::fill(readyL_.begin(), readyL_.end(), 0.f);
    std::fill(readyR_.begin(), readyR_.end(), 0.f);
    std::fill(pL_.begin(), pL_.end(), 0.f);
    std::fill(pR_.begin(), pR_.end(), 0.f);
    std::fill(pLR_.begin(), pLR_.end(), 0.f);
    std::fill(gMask_.begin(), gMask_.end(), 0.f);
    std::fill(smoothMask_.begin(), smoothMask_.end(), 0.f);
    std::fill(subDelayL_.begin(), subDelayL_.end(), 0.f);
    std::fill(subDelayR_.begin(), subDelayR_.end(), 0.f);
    std::fill(dryDelayL_.begin(), dryDelayL_.end(), 0.f);
    std::fill(dryDelayR_.begin(), dryDelayR_.end(), 0.f);
    for (int i = 0; i < 2; i++) {
        highL_[i].clear();
        highR_[i].clear();
        lowL_[i].clear();
        lowR_[i].clear();
    }
}

}
