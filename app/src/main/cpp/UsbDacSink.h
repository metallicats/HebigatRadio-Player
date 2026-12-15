#pragma once

#include <cstdint>
#include <string>

namespace hebigat {

/**
 * User-space USB Audio Class (UAC1/UAC2) exclusive DAC sink backed by libusb
 * (for Android 8-13 exclusive DAC access when Android 14+ BIT_PERFECT mixer is unavailable).
 */
class UsbDacSink {
public:
    UsbDacSink();
    ~UsbDacSink();

    bool attachDeviceFd(int32_t fd, const std::string& deviceName);
    bool configureSampleRate(int32_t sampleRateHz, int32_t bitDepth);
    void detach();

    bool isAttached() const { return attached_; }
    bool isLibUsbActive() const;
    int32_t negotiatedSampleRateHz() const { return sampleRateHz_; }
    std::string deviceName() const { return deviceName_; }

private:
    struct Impl;
    Impl* impl_ = nullptr;
    bool attached_ = false;
    int32_t usbFd_ = -1;
    int32_t sampleRateHz_ = 0;
    int32_t bitDepth_ = 16;
    std::string deviceName_;
};

}  // namespace hebigat
