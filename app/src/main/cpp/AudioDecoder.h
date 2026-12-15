#pragma once

#include <cstdint>
#include <string>

namespace hebigat {

struct AudioFormatInfo {
    int32_t sampleRateHz = 44100;
    int32_t channelCount = 2;
    int32_t bitDepth = 16;
    int64_t durationMs = 0;
    std::string codecName = "PCM";
};

class AudioDecoder {
public:
    virtual ~AudioDecoder() = default;
    virtual bool open(const std::string& uriOrPath, AudioFormatInfo& outFormat) = 0;
    virtual int32_t readInterleavedFloat(float* outBuffer, int32_t maxFrames) = 0;
    virtual bool seekToMs(int64_t positionMs) = 0;
    virtual void close() = 0;
    virtual std::string decoderName() const = 0;
};

class FFmpegDecoder final : public AudioDecoder {
public:
    FFmpegDecoder();
    ~FFmpegDecoder() override;

    bool open(const std::string& uriOrPath, AudioFormatInfo& outFormat) override;
    int32_t readInterleavedFloat(float* outBuffer, int32_t maxFrames) override;
    bool seekToMs(int64_t positionMs) override;
    void close() override;
    std::string decoderName() const override;

private:
    struct Impl;
    Impl* impl_ = nullptr;
};

}  // namespace hebigat
