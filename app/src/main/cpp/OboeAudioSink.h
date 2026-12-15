#pragma once

#include "SpscRingBuffer.h"
#include <oboe/Oboe.h>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>

namespace hebigat {

/**
 * Google Oboe (AAudio / OpenSL ES) output sink supporting Exclusive sharing mode,
 * hardware sample rate matching (44.1 kHz - 384 kHz), and clean sample-rate tear-down.
 */
class OboeAudioSink final : public oboe::AudioStreamDataCallback {
public:
    explicit OboeAudioSink(SpscRingBuffer& ringBuffer);
    ~OboeAudioSink() override;

    bool open(
        int32_t sampleRateHz,
        int32_t channelCount,
        bool exclusiveBitPerfect,
        int32_t preferredDeviceId = oboe::kUnspecified
    );

    bool start();
    void pause();
    void drainAndClose();

    bool isOpen() const;
    int32_t activeSampleRateHz() const { return activeSampleRateHz_; }
    bool isExclusiveMode() const { return exclusiveActive_; }
    std::string backendLabel() const;

    oboe::DataCallbackResult onAudioReady(
        oboe::AudioStream* audioStream,
        void* audioData,
        int32_t numFrames
    ) override;

private:
    SpscRingBuffer& ringBuffer_;
    std::mutex streamMutex_;
    std::shared_ptr<oboe::AudioStream> stream_;
    int32_t activeSampleRateHz_ = 0;
    int32_t channelCount_ = 2;
    bool exclusiveActive_ = false;
    bool usingAAudio_ = false;
};

}  // namespace hebigat
