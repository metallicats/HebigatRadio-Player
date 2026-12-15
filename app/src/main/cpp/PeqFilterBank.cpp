#include "PeqFilterBank.h"

#include <algorithm>
#include <cmath>

namespace hebigat {

namespace {
constexpr double kPi = 3.14159265358979323846264338327950288;
}

PeqFilterBank::PeqFilterBank() = default;

void PeqFilterBank::setSampleRate(int32_t sampleRateHz) {
    std::lock_guard<std::mutex> lock(mutex_);
    const int32_t clamped = std::max(8000, sampleRateHz);
    if (sampleRateHz_ != clamped) {
        sampleRateHz_ = clamped;
        rebuildStagesLocked();
    }
}

void PeqFilterBank::setConfig(bool enabled, double preampDb, double replayGainDb) {
    std::lock_guard<std::mutex> lock(mutex_);
    enabled_ = enabled;
    preampDb_ = std::clamp(preampDb, -24.0, 24.0);
    replayGainDb_ = std::clamp(replayGainDb, -24.0, 24.0);
    linearPreGain_ = std::pow(10.0, (preampDb_ + replayGainDb_) / 20.0);
}

void PeqFilterBank::setBands(const std::vector<PeqBandSpec>& bands) {
    std::lock_guard<std::mutex> lock(mutex_);
    specs_ = bands;
    rebuildStagesLocked();
}

void PeqFilterBank::resetState() {
    std::lock_guard<std::mutex> lock(mutex_);
    for (auto& stage : stages_) {
        for (auto& ch : stage.channelState) {
            ch.z1 = 0.0;
            ch.z2 = 0.0;
        }
    }
}

bool PeqFilterBank::isEnabled() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return enabled_;
}

int32_t PeqFilterBank::activeBandCount() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return static_cast<int32_t>(stages_.size());
}

void PeqFilterBank::processInterleavedFloat(
    float* interleavedSamples,
    int32_t frameCount,
    int32_t channelCount,
    bool forceBypass
) {
    if (!interleavedSamples || frameCount <= 0 || channelCount <= 0) return;

    std::lock_guard<std::mutex> lock(mutex_);
    if (forceBypass || !enabled_) return;

    const int32_t safeChannels = std::min(channelCount, kMaxChannels);
    const double preGain = linearPreGain_;

    for (int32_t frame = 0; frame < frameCount; ++frame) {
        const int32_t baseIdx = frame * channelCount;
        for (int32_t ch = 0; ch < safeChannels; ++ch) {
            double x = static_cast<double>(interleavedSamples[baseIdx + ch]) * preGain;
            for (auto& stage : stages_) {
                const auto& c = stage.coeffs;
                auto& s = stage.channelState[static_cast<size_t>(ch)];
                const double y = c.b0 * x + s.z1;
                s.z1 = c.b1 * x - c.a1 * y + s.z2;
                s.z2 = c.b2 * x - c.a2 * y;
                x = y;
            }
            if (!std::isfinite(x)) {
                x = 0.0;
            }
            interleavedSamples[baseIdx + ch] = static_cast<float>(std::clamp(x, -1.0, 1.0));
        }
    }
}

void PeqFilterBank::processInterleavedPcm16(
    int16_t* interleavedSamples,
    int32_t frameCount,
    int32_t channelCount,
    bool forceBypass
) {
    if (!interleavedSamples || frameCount <= 0 || channelCount <= 0) return;

    std::lock_guard<std::mutex> lock(mutex_);
    if (forceBypass || !enabled_) return;

    const int32_t safeChannels = std::min(channelCount, kMaxChannels);
    const double preGain = linearPreGain_;
    constexpr double kInv32768 = 1.0 / 32768.0;

    for (int32_t frame = 0; frame < frameCount; ++frame) {
        const int32_t baseIdx = frame * channelCount;
        for (int32_t ch = 0; ch < safeChannels; ++ch) {
            double x = (static_cast<double>(interleavedSamples[baseIdx + ch]) * kInv32768) * preGain;
            for (auto& stage : stages_) {
                const auto& c = stage.coeffs;
                auto& s = stage.channelState[static_cast<size_t>(ch)];
                const double y = c.b0 * x + s.z1;
                s.z1 = c.b1 * x - c.a1 * y + s.z2;
                s.z2 = c.b2 * x - c.a2 * y;
                x = y;
            }
            if (!std::isfinite(x)) {
                x = 0.0;
            }
            const double clamped = std::clamp(x * 32767.0, -32768.0, 32767.0);
            interleavedSamples[baseIdx + ch] = static_cast<int16_t>(std::lrint(clamped));
        }
    }
}

void PeqFilterBank::rebuildStagesLocked() {
    stages_.clear();
    const double fs = static_cast<double>(sampleRateHz_);
    for (const auto& spec : specs_) {
        if (!spec.enabled || std::abs(spec.gainDb) < 1e-4) continue;
        CompiledStage stage;
        stage.coeffs = computeCoefficients(spec, fs);
        stages_.push_back(stage);
    }
}

PeqFilterBank::BiquadCoeffs PeqFilterBank::computeCoefficients(
    const PeqBandSpec& spec,
    double sampleRateHz
) {
    const double nyquistSafe = std::max(20.0, sampleRateHz * 0.495);
    const double f0 = std::clamp(spec.frequencyHz, 10.0, nyquistSafe);
    const double q = std::clamp(spec.q, 0.1, 20.0);
    const double gainDb = std::clamp(spec.gainDb, -24.0, 24.0);

    const double A = std::pow(10.0, gainDb / 40.0);
    const double w0 = 2.0 * kPi * f0 / sampleRateHz;
    const double cosw0 = std::cos(w0);
    const double sinw0 = std::sin(w0);
    const double alpha = sinw0 / (2.0 * q);

    double b0 = 1.0;
    double b1 = 0.0;
    double b2 = 0.0;
    double a0 = 1.0;
    double a1 = 0.0;
    double a2 = 0.0;

    switch (spec.type) {
        case BiquadType::PEAKING: {
            b0 = 1.0 + alpha * A;
            b1 = -2.0 * cosw0;
            b2 = 1.0 - alpha * A;
            a0 = 1.0 + alpha / A;
            a1 = -2.0 * cosw0;
            a2 = 1.0 - alpha / A;
            break;
        }
        case BiquadType::LOW_SHELF: {
            const double twoSqrtAAlpha = 2.0 * std::sqrt(A) * alpha;
            b0 = A * ((A + 1.0) - (A - 1.0) * cosw0 + twoSqrtAAlpha);
            b1 = 2.0 * A * ((A - 1.0) - (A + 1.0) * cosw0);
            b2 = A * ((A + 1.0) - (A - 1.0) * cosw0 - twoSqrtAAlpha);
            a0 = (A + 1.0) + (A - 1.0) * cosw0 + twoSqrtAAlpha;
            a1 = -2.0 * ((A - 1.0) + (A + 1.0) * cosw0);
            a2 = (A + 1.0) + (A - 1.0) * cosw0 - twoSqrtAAlpha;
            break;
        }
        case BiquadType::HIGH_SHELF: {
            const double twoSqrtAAlpha = 2.0 * std::sqrt(A) * alpha;
            b0 = A * ((A + 1.0) + (A - 1.0) * cosw0 + twoSqrtAAlpha);
            b1 = -2.0 * A * ((A - 1.0) + (A + 1.0) * cosw0);
            b2 = A * ((A + 1.0) + (A - 1.0) * cosw0 - twoSqrtAAlpha);
            a0 = (A + 1.0) - (A - 1.0) * cosw0 + twoSqrtAAlpha;
            a1 = 2.0 * ((A - 1.0) - (A + 1.0) * cosw0);
            a2 = (A + 1.0) - (A - 1.0) * cosw0 - twoSqrtAAlpha;
            break;
        }
    }

    const double invA0 = (std::abs(a0) > 1e-12) ? (1.0 / a0) : 1.0;
    BiquadCoeffs coeffs;
    coeffs.b0 = b0 * invA0;
    coeffs.b1 = b1 * invA0;
    coeffs.b2 = b2 * invA0;
    coeffs.a1 = a1 * invA0;
    coeffs.a2 = a2 * invA0;
    return coeffs;
}

}  // namespace hebigat
