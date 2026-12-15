#pragma once

#include "AudioDecoder.h"
#include "OboeAudioSink.h"
#include "PeqFilterBank.h"
#include "SpscRingBuffer.h"
#include "UsbDacSink.h"

#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

namespace hebigat {

struct NativeEngineConfig {
    bool exclusiveBitPerfect = false;
    bool allowEqInBitPerfect = false;
    int32_t preferredDeviceId = 0;
    std::string outputDeviceName = "Android Audio";
};

class NativeAudioEngine {
public:
    NativeAudioEngine();
    ~NativeAudioEngine();

    void configure(const NativeEngineConfig& config);
    bool attachUsbDacFd(int32_t fd, const std::string& deviceName);
    void detachUsbDac();

    /**
     * Prepares the output sink for a track with the given sample rate and bit depth.
     * Performs clean stream tear-down whenever sampleRateHz changes.
     */
    bool prepareOutputForSampleRate(int32_t sampleRateHz, int32_t channelCount, int32_t bitDepth);

    void configurePeq(bool enabled, double preampDb, double replayGainDb);
    void setPeqBands(const std::vector<PeqBandSpec>& bands);
    void resetPeqState();
    void setExternalPcmFormat(int32_t sampleRateHz);

    void processExternalPcm16(int16_t* samples, int32_t frameCount, int32_t channelCount);
    void processExternalFloat(float* samples, int32_t frameCount, int32_t channelCount);

    bool openSource(const std::string& uriOrPath);
    bool start();
    void pause();
    void stop();
    bool seekToMs(int64_t positionMs);

    int32_t hardwareSampleRateHz() const;
    bool isBitPerfectActive() const;
    bool isDspBypassed() const;
    std::string pipelineSummary() const;
    std::string versionString() const;

private:
    void startDecodeLoop();
    void stopDecodeLoop();

    SpscRingBuffer ringBuffer_;
    std::unique_ptr<FFmpegDecoder> decoder_;
    std::unique_ptr<OboeAudioSink> oboeSink_;
    std::unique_ptr<UsbDacSink> usbDacSink_;
    PeqFilterBank peqBank_;

    mutable std::mutex stateMutex_;
    NativeEngineConfig config_;
    AudioFormatInfo currentFormat_;
    int32_t currentOutputRateHz_ = 0;

    std::atomic<bool> playing_{false};
    std::atomic<bool> decodeRunning_{false};
    std::thread decodeThread_;
};

}  // namespace hebigat
