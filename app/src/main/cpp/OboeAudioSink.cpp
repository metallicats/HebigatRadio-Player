#include "OboeAudioSink.h"

#include <android/log.h>
#include <cstring>

namespace hebigat {

namespace {
constexpr const char* kTag = "HebigatOboeSink";
}

OboeAudioSink::OboeAudioSink(SpscRingBuffer& ringBuffer) : ringBuffer_(ringBuffer) {}

OboeAudioSink::~OboeAudioSink() {
    drainAndClose();
}

bool OboeAudioSink::open(
    int32_t sampleRateHz,
    int32_t channelCount,
    bool exclusiveBitPerfect,
    int32_t preferredDeviceId
) {
    // Always perform clean tear-down before re-initializing at a new sample rate
    drainAndClose();

    std::lock_guard<std::mutex> lock(streamMutex_);
    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(
            exclusiveBitPerfect ? oboe::SharingMode::Exclusive : oboe::SharingMode::Shared
        )
        ->setFormat(oboe::AudioFormat::Float)
        ->setChannelCount(channelCount > 0 ? channelCount : 2)
        ->setSampleRate(sampleRateHz > 0 ? sampleRateHz : 44100)
        ->setSampleRateConversionQuality(
            exclusiveBitPerfect
                ? oboe::SampleRateConversionQuality::None
                : oboe::SampleRateConversionQuality::High
        )
        ->setUsage(oboe::Usage::Media)
        ->setContentType(oboe::ContentType::Music)
        ->setDataCallback(this);

    if (preferredDeviceId != oboe::kUnspecified) {
        builder.setDeviceId(preferredDeviceId);
    }

    oboe::Result result = builder.openStream(stream_);
    if (result != oboe::Result::OK || !stream_) {
        __android_log_print(
            ANDROID_LOG_ERROR,
            kTag,
            "Failed to open Oboe stream (%d Hz): %s",
            sampleRateHz,
            oboe::convertToText(result)
        );
        stream_.reset();
        return false;
    }

    activeSampleRateHz_ = stream_->getSampleRate();
    channelCount_ = stream_->getChannelCount();
    exclusiveActive_ = (stream_->getSharingMode() == oboe::SharingMode::Exclusive);
    usingAAudio_ = (stream_->getAudioApi() == oboe::AudioApi::AAudio);

    __android_log_print(
        ANDROID_LOG_INFO,
        kTag,
        "Opened Oboe %s stream: %d Hz, %d ch, exclusive=%d",
        usingAAudio_ ? "AAudio" : "OpenSLES",
        activeSampleRateHz_,
        channelCount_,
        exclusiveActive_ ? 1 : 0
    );
    return true;
}

bool OboeAudioSink::start() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_) return false;
    return stream_->requestStart() == oboe::Result::OK;
}

void OboeAudioSink::pause() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (stream_) {
        stream_->requestPause();
    }
}

void OboeAudioSink::drainAndClose() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (stream_) {
        stream_->requestStop();
        stream_->close();
        stream_.reset();
    }
    ringBuffer_.clear();
    activeSampleRateHz_ = 0;
    exclusiveActive_ = false;
}

bool OboeAudioSink::isOpen() const {
    return stream_ != nullptr;
}

std::string OboeAudioSink::backendLabel() const {
    if (!stream_) return "Oboe (Idle)";
    const std::string api = usingAAudio_ ? "Oboe AAudio" : "Oboe OpenSLES";
    return exclusiveActive_ ? (api + " Exclusive") : api;
}

oboe::DataCallbackResult OboeAudioSink::onAudioReady(
    oboe::AudioStream* /* audioStream */,
    void* audioData,
    int32_t numFrames
) {
    auto* out = static_cast<float*>(audioData);
    const size_t totalSamples = static_cast<size_t>(numFrames) * static_cast<size_t>(channelCount_);
    const size_t readSamples = ringBuffer_.read(out, totalSamples);
    if (readSamples < totalSamples) {
        std::memset(out + readSamples, 0, (totalSamples - readSamples) * sizeof(float));
    }
    return oboe::DataCallbackResult::Continue;
}

}  // namespace hebigat
