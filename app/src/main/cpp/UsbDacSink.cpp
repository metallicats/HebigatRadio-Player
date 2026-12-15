#include "UsbDacSink.h"

#include <android/log.h>

#ifdef HEBIGAT_HAS_LIBUSB
#include <libusb-1.0/libusb.h>
#endif

namespace hebigat {

namespace {
constexpr const char* kTag = "HebigatUsbDacSink";
}

struct UsbDacSink::Impl {
#ifdef HEBIGAT_HAS_LIBUSB
    libusb_context* ctx = nullptr;
    libusb_device_handle* handle = nullptr;
#endif
};

UsbDacSink::UsbDacSink() : impl_(new Impl()) {}

UsbDacSink::~UsbDacSink() {
    detach();
    delete impl_;
    impl_ = nullptr;
}

bool UsbDacSink::attachDeviceFd(int32_t fd, const std::string& deviceName) {
    detach();
    if (fd < 0) return false;

    usbFd_ = fd;
    deviceName_ = deviceName.empty() ? "USB Audio DAC" : deviceName;

#ifdef HEBIGAT_HAS_LIBUSB
    libusb_set_option(nullptr, LIBUSB_OPTION_NO_DEVICE_DISCOVERY, nullptr);
    if (libusb_init(&impl_->ctx) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "libusb_init failed");
        return false;
    }
    if (libusb_wrap_sys_device(impl_->ctx, static_cast<intptr_t>(fd), &impl_->handle) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "libusb_wrap_sys_device failed for fd=%d", fd);
        detach();
        return false;
    }
    attached_ = true;
    __android_log_print(ANDROID_LOG_INFO, kTag, "libusb attached to %s (fd=%d)", deviceName_.c_str(), fd);
    return true;
#else
    // Track attached USB DAC descriptor even when optional libusb prebuilt is not bundled
    attached_ = true;
    __android_log_print(
        ANDROID_LOG_INFO,
        kTag,
        "USB DAC descriptor registered (%s, fd=%d); using Oboe Exclusive fallback",
        deviceName_.c_str(),
        fd
    );
    return true;
#endif
}

bool UsbDacSink::configureSampleRate(int32_t sampleRateHz, int32_t bitDepth) {
    if (!attached_ || sampleRateHz <= 0) return false;
    sampleRateHz_ = sampleRateHz;
    bitDepth_ = bitDepth;

#ifdef HEBIGAT_HAS_LIBUSB
    // UAC2 Clock Source SET_CUR control transfer (CS_SAM_FREQ_CONTROL = 0x01)
    uint8_t ratePayload[4] = {
        static_cast<uint8_t>(sampleRateHz & 0xFF),
        static_cast<uint8_t>((sampleRateHz >> 8) & 0xFF),
        static_cast<uint8_t>((sampleRateHz >> 16) & 0xFF),
        static_cast<uint8_t>((sampleRateHz >> 24) & 0xFF)
    };
    const int rc = libusb_control_transfer(
        impl_->handle,
        0x21,       // Host-to-device, Class, Interface
        0x01,       // CUR
        0x0100,     // SAM_FREQ_CONTROL
        0x0000,
        ratePayload,
        sizeof(ratePayload),
        500
    );
    __android_log_print(ANDROID_LOG_INFO, kTag, "UAC SET_CUR %d Hz result=%d", sampleRateHz, rc);
#endif
    return true;
}

void UsbDacSink::detach() {
#ifdef HEBIGAT_HAS_LIBUSB
    if (impl_->handle) {
        libusb_close(impl_->handle);
        impl_->handle = nullptr;
    }
    if (impl_->ctx) {
        libusb_exit(impl_->ctx);
        impl_->ctx = nullptr;
    }
#endif
    attached_ = false;
    usbFd_ = -1;
    sampleRateHz_ = 0;
    deviceName_.clear();
}

bool UsbDacSink::isLibUsbActive() const {
#ifdef HEBIGAT_HAS_LIBUSB
    return attached_ && impl_->handle != nullptr;
#else
    return false;
#endif
}

}  // namespace hebigat
