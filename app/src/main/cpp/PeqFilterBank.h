#pragma once

#include <array>
#include <cstdint>
#include <mutex>
#include <vector>

namespace hebigat {

enum class BiquadType : int32_t {
    PEAKING = 0,
    LOW_SHELF = 1,
    HIGH_SHELF = 2
};

struct PeqBandSpec {
    bool enabled = true;
    BiquadType type = BiquadType::PEAKING;
    double frequencyHz = 1000.0;
    double gainDb = 0.0;
    double q = 1.41;
};

/**
 * Bypassable 64-bit floating-point (double) Direct Form II Transposed biquad filter bank
 * for Parametric EQ (AutoEQ profiles) + ReplayGain.
 */
class PeqFilterBank {
public:
    static constexpr int32_t kMaxChannels = 8;

    PeqFilterBank();

    void setSampleRate(int32_t sampleRateHz);
    void setConfig(bool enabled, double preampDb, double replayGainDb);
    void setBands(const std::vector<PeqBandSpec>& bands);
    void resetState();

    bool isEnabled() const;
    int32_t activeBandCount() const;

    void processInterleavedFloat(
        float* interleavedSamples,
        int32_t frameCount,
        int32_t channelCount,
        bool forceBypass = false
    );

    void processInterleavedPcm16(
        int16_t* interleavedSamples,
        int32_t frameCount,
        int32_t channelCount,
        bool forceBypass = false
    );

private:
    struct BiquadCoeffs {
        double b0 = 1.0;
        double b1 = 0.0;
        double b2 = 0.0;
        double a1 = 0.0;
        double a2 = 0.0;
    };

    struct BiquadChannelState {
        double z1 = 0.0;
        double z2 = 0.0;
    };

    struct CompiledStage {
        BiquadCoeffs coeffs;
        std::array<BiquadChannelState, kMaxChannels> channelState{};
    };

    void rebuildStagesLocked();
    static BiquadCoeffs computeCoefficients(const PeqBandSpec& spec, double sampleRateHz);

    mutable std::mutex mutex_;
    int32_t sampleRateHz_ = 48000;
    bool enabled_ = false;
    double preampDb_ = 0.0;
    double replayGainDb_ = 0.0;
    double linearPreGain_ = 1.0;
    std::vector<PeqBandSpec> specs_;
    std::vector<CompiledStage> stages_;
};

}  // namespace hebigat
