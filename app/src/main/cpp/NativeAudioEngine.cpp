#include "NativeAudioEngine.h"

#include <android/log.h>
#include <chrono>
#include <sstream>
#include <vector>

namespace hebigat {

namespace {
constexpr const char* kTag = "HebigatNativeEngine";
}

NativeAudioEngine::NativeAudioEngine()
    : ringBuffer_(131072),
      decoder_(std::make_unique<FFmpegDecoder>()),
      oboeSink_(std::make_unique<OboeAudioSink>(ringBuffer_)),
      usbDacSink_(std::make_unique<UsbDacSink>()) {}

NativeAudioEngine::~NativeAudioEngine() {
    stop();
}

void NativeAudioEngine::configure(const NativeEngineConfig& config) {
    std::lock_guard<std::mutex> lock(stateMutex_);
    config_ = config;
}

bool NativeAudioEngine::attachUsbDacFd(int32_t fd, const std::string& deviceName) {
    std::lock_guard<std::mutex> lock(stateMutex_);
    const bool ok = usbDacSink_->attachDeviceFd(fd, deviceName);
    if (ok && currentOutputRateHz_ > 0) {
        usbDacSink_->configureSampleRate(currentOutputRateHz_, currentFormat_.bitDepth);
    }
    return ok;
}

void NativeAudioEngine::detachUsbDac() {
    std::lock_guard<std::mutex> lock(stateMutex_);
    usbDacSink_->detach();
}

bool NativeAudioEngine::prepareOutputForSampleRate(
    int32_t sampleRateHz,
    int32_t channelCount,
    int32_t bitDepth
) {
    std::lock_guard<std::mutex> lock(stateMutex_);
    const int32_t targetRate = (sampleRateHz > 0) ? sampleRateHz : 44100;
    const int32_t targetChannels = (channelCount > 0) ? channelCount : 2;

    peqBank_.setSampleRate(targetRate);
    peqBank_.resetState();

    if (currentOutputRateHz_ != targetRate || !oboeSink_->isOpen()) {
        __android_log_print(
            ANDROID_LOG_INFO,
            kTag,
            "Sample rate tear-down: %d Hz -> %d Hz",
            currentOutputRateHz_,
            targetRate
        );
        oboeSink_->drainAndClose();
        if (usbDacSink_->isAttached() && config_.exclusiveBitPerfect) {
            usbDacSink_->configureSampleRate(targetRate, bitDepth);
        }
        const bool opened = oboeSink_->open(
            targetRate,
            targetChannels,
            config_.exclusiveBitPerfect,
            config_.preferredDeviceId
        );
        if (!opened) return false;
        currentOutputRateHz_ = oboeSink_->activeSampleRateHz();
        peqBank_.setSampleRate(currentOutputRateHz_);
    }
    return true;
}

void NativeAudioEngine::configurePeq(bool enabled, double preampDb, double replayGainDb) {
    peqBank_.setConfig(enabled, preampDb, replayGainDb);
}

void NativeAudioEngine::setPeqBands(const std::vector<PeqBandSpec>& bands) {
    peqBank_.setBands(bands);
}

void NativeAudioEngine::resetPeqState() {
    peqBank_.resetState();
}

void NativeAudioEngine::setExternalPcmFormat(int32_t sampleRateHz) {
    peqBank_.setSampleRate(sampleRateHz);
    peqBank_.resetState();
}

void NativeAudioEngine::processExternalPcm16(
    int16_t* samples,
    int32_t frameCount,
    int32_t channelCount
) {
    peqBank_.processInterleavedPcm16(samples, frameCount, channelCount, isDspBypassed());
}

void NativeAudioEngine::processExternalFloat(
    float* samples,
    int32_t frameCount,
    int32_t channelCount
) {
    peqBank_.processInterleavedFloat(samples, frameCount, channelCount, isDspBypassed());
}

bool NativeAudioEngine::openSource(const std::string& uriOrPath) {
    stop();
    AudioFormatInfo format;
    if (!decoder_->open(uriOrPath, format)) {
        return false;
    }
    {
        std::lock_guard<std::mutex> lock(stateMutex_);
        currentFormat_ = format;
    }
    return prepareOutputForSampleRate(format.sampleRateHz, format.channelCount, format.bitDepth);
}

bool NativeAudioEngine::start() {
    if (!oboeSink_->isOpen()) return false;
    playing_.store(true, std::memory_order_release);
    startDecodeLoop();
    return oboeSink_->start();
}

void NativeAudioEngine::pause() {
    playing_.store(false, std::memory_order_release);
    oboeSink_->pause();
}

void NativeAudioEngine::stop() {
    playing_.store(false, std::memory_order_release);
    stopDecodeLoop();
    oboeSink_->drainAndClose();
    decoder_->close();
    peqBank_.resetState();
    std::lock_guard<std::mutex> lock(stateMutex_);
    currentOutputRateHz_ = 0;
}

bool NativeAudioEngine::seekToMs(int64_t positionMs) {
    ringBuffer_.clear();
    peqBank_.resetState();
    return decoder_->seekToMs(positionMs);
}

int32_t NativeAudioEngine::hardwareSampleRateHz() const {
    std::lock_guard<std::mutex> lock(stateMutex_);
    if (usbDacSink_->isAttached() && usbDacSink_->negotiatedSampleRateHz() > 0) {
        return usbDacSink_->negotiatedSampleRateHz();
    }
    return currentOutputRateHz_;
}

bool NativeAudioEngine::isBitPerfectActive() const {
    std::lock_guard<std::mutex> lock(stateMutex_);
    return config_.exclusiveBitPerfect &&
           (usbDacSink_->isAttached() || oboeSink_->isExclusiveMode());
}

bool NativeAudioEngine::isDspBypassed() const {
    std::lock_guard<std::mutex> lock(stateMutex_);
    const bool bitPerfect = config_.exclusiveBitPerfect &&
        (usbDacSink_->isAttached() || oboeSink_->isExclusiveMode());
    if (bitPerfect && !config_.allowEqInBitPerfect) {
        return true;
    }
    return !peqBank_.isEnabled();
}

std::string NativeAudioEngine::pipelineSummary() const {
    const bool bypassed = isDspBypassed();
    std::lock_guard<std::mutex> lock(stateMutex_);
    std::ostringstream oss;
    oss << currentFormat_.codecName << " " << currentFormat_.bitDepth << "-bit"
        << " -> " << decoder_->decoderName()
        << " -> ";
    if (config_.exclusiveBitPerfect && !config_.allowEqInBitPerfect &&
        (usbDacSink_->isAttached() || oboeSink_->isExclusiveMode())) {
        oss << "DSP Bypassed (Bit-Perfect)";
    } else if (!bypassed) {
        oss << "64-bit PEQ (" << peqBank_.activeBandCount() << " bands)";
    } else {
        oss << "DSP Bypassed";
    }
    oss << " -> ";
    if (usbDacSink_->isAttached()) {
        oss << usbDacSink_->deviceName();
        if (usbDacSink_->isLibUsbActive()) {
            oss << " (libusb)";
        } else {
            oss << " (" << oboeSink_->backendLabel() << ")";
        }
    } else {
        oss << oboeSink_->backendLabel();
    }
    return oss.str();
}

std::string NativeAudioEngine::versionString() const {
    std::string label = "Hebigat C++ Engine (Oboe + 64-bit PEQ";
#ifdef HEBIGAT_HAS_FFMPEG
    label += " + FFmpeg";
#endif
#ifdef HEBIGAT_HAS_LIBUSB
    label += " + libusb";
#endif
    label += ")";
    return label;
}

void NativeAudioEngine::startDecodeLoop() {
    if (decodeRunning_.exchange(true)) return;
    decodeThread_ = std::thread([this]() {
        std::vector<float> chunk(2048 * 2);
        while (decodeRunning_.load(std::memory_order_acquire)) {
            if (!playing_.load(std::memory_order_acquire)) {
                std::this_thread::sleep_for(std::chrono::milliseconds(10));
                continue;
            }
            if (ringBuffer_.availableToRead() > ringBuffer_.capacity() / 2) {
                std::this_thread::sleep_for(std::chrono::milliseconds(5));
                continue;
            }
            const int32_t frames = decoder_->readInterleavedFloat(chunk.data(), 2048);
            if (frames > 0) {
                const int32_t channels = std::max(1, currentFormat_.channelCount);
                peqBank_.processInterleavedFloat(chunk.data(), frames, channels, isDspBypassed());
                const size_t samples = static_cast<size_t>(frames) * static_cast<size_t>(channels);
                ringBuffer_.write(chunk.data(), samples);
            } else {
                std::this_thread::sleep_for(std::chrono::milliseconds(15));
            }
        }
    });
}

void NativeAudioEngine::stopDecodeLoop() {
    decodeRunning_.store(false, std::memory_order_release);
    if (decodeThread_.joinable()) {
        decodeThread_.join();
    }
}

}  // namespace hebigat
