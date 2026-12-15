package com.hebigat.radio.nativeaudio

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages USB DAC detection and bit-perfect output routing:
 * - Android 14+ (API 34+): Uses AudioManager.setPreferredMixerAttributes(MIXER_BEHAVIOR_BIT_PERFECT).
 * - Android 8-13 (API 26-33): Discovers UAC1/UAC2 USB Audio devices via UsbManager and hands
 *   the connection file descriptor to NativeAudioEngineBridge (libusb / Oboe Exclusive).
 */
class BitPerfectAudioRouter(
    private val context: Context
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val _dacState = MutableStateFlow(UsbDacState())
    val dacState: StateFlow<UsbDacState> = _dacState.asStateFlow()

    private var activeUsbConnection: UsbDeviceConnection? = null
    private var lastAppliedRateHz: Int = 0

    fun refreshDevices(): UsbDacState {
        val usbAudioDevice = findConnectedUsbAudioDevice()
        if (usbAudioDevice == null) {
            releaseUsbConnection()
            val state = UsbDacState(
                isConnected = false,
                deviceName = "Android AudioTrack",
                routingMode = if (NativeAudioEngineBridge.isNativeLoaded) {
                    OutputRoutingMode.OBOE_SHARED
                } else {
                    OutputRoutingMode.ANDROID_AUDIO_TRACK
                }
            )
            _dacState.value = state
            return state
        }

        val name = usbAudioDevice.productName?.toString()?.takeIf { it.isNotBlank() }
            ?: "USB Audio DAC"
        val supportsApi34BitPerfect = hasAndroid14BitPerfectSupport(usbAudioDevice)
        val state = UsbDacState(
            isConnected = true,
            deviceName = name,
            audioDeviceId = usbAudioDevice.id,
            routingMode = if (supportsApi34BitPerfect) {
                OutputRoutingMode.ANDROID_14_BIT_PERFECT
            } else {
                OutputRoutingMode.USB_DAC_EXCLUSIVE
            },
            negotiatedSampleRateHz = lastAppliedRateHz,
            supportsAndroid14BitPerfect = supportsApi34BitPerfect
        )
        _dacState.value = state
        return state
    }

    fun applyRoutingForTrack(
        sampleRateHz: Int,
        bitDepth: Int,
        exclusiveBitPerfectEnabled: Boolean,
        allowEqOverride: Boolean
    ): RoutingDecision {
        val currentDac = refreshDevices()
        val decision = AudioRoutingPolicy.evaluate(
            sourceSampleRateHz = sampleRateHz,
            previousHardwareRateHz = lastAppliedRateHz,
            dacState = currentDac,
            exclusiveBitPerfectEnabled = exclusiveBitPerfectEnabled,
            allowEqOverride = allowEqOverride,
            nativeEngineLoaded = NativeAudioEngineBridge.isNativeLoaded
        )

        if (decision.isBitPerfect) {
            if (decision.routingMode == OutputRoutingMode.ANDROID_14_BIT_PERFECT) {
                configureAndroid14BitPerfect(decision.targetSampleRateHz)
            } else {
                attachLegacyUsbDacIfPermitted(currentDac.deviceName)
            }
        } else {
            clearAndroid14PreferredMixer()
            releaseUsbConnection()
        }

        if (NativeAudioEngineBridge.isNativeLoaded) {
            NativeAudioEngineBridge.configureOutput(
                exclusiveBitPerfect = decision.isBitPerfect,
                allowEqInBitPerfect = allowEqOverride,
                preferredDeviceId = currentDac.audioDeviceId,
                outputDeviceName = currentDac.deviceName
            )
            if (decision.requiresStreamTearDown || lastAppliedRateHz == 0) {
                NativeAudioEngineBridge.prepareSampleRate(
                    sampleRateHz = decision.targetSampleRateHz,
                    channelCount = 2,
                    bitDepth = if (bitDepth > 0) bitDepth else 16
                )
            }
        }

        lastAppliedRateHz = decision.targetSampleRateHz
        _dacState.value = currentDac.copy(
            routingMode = decision.routingMode,
            negotiatedSampleRateHz = decision.targetSampleRateHz
        )
        return decision
    }

    private fun findConnectedUsbAudioDevice(): AudioDeviceInfo? {
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { device ->
            device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                device.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
    }

    private fun hasAndroid14BitPerfectSupport(device: AudioDeviceInfo): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        return runCatching {
            audioManager.getSupportedMixerAttributes(device).any { attr ->
                attr.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
            }
        }.getOrDefault(false)
    }

    private fun configureAndroid14BitPerfect(targetSampleRateHz: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val device = findConnectedUsbAudioDevice() ?: return
        runCatching {
            val supported = audioManager.getSupportedMixerAttributes(device)
            val bitPerfectMatch = supported.firstOrNull { attr ->
                attr.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                    attr.format.sampleRate == targetSampleRateHz
            } ?: supported.firstOrNull { attr ->
                attr.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
            } ?: return

            val mediaAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()

            val desiredFormat = AudioFormat.Builder(bitPerfectMatch.format)
                .setSampleRate(targetSampleRateHz)
                .build()
            val desiredMixer = AudioMixerAttributes.Builder(desiredFormat)
                .setMixerBehavior(AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT)
                .build()

            audioManager.setPreferredMixerAttributes(mediaAttrs, device, desiredMixer)
        }
    }

    private fun clearAndroid14PreferredMixer() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val device = findConnectedUsbAudioDevice() ?: return
        runCatching {
            val mediaAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            audioManager.clearPreferredMixerAttributes(mediaAttrs, device)
        }
    }

    private fun attachLegacyUsbDacIfPermitted(deviceName: String) {
        val manager = usbManager ?: return
        val usbDevice = manager.deviceList.values.firstOrNull { isUsbAudioDevice(it) } ?: return
        if (!manager.hasPermission(usbDevice)) return

        if (activeUsbConnection == null) {
            val conn = manager.openDevice(usbDevice) ?: return
            activeUsbConnection = conn
            NativeAudioEngineBridge.attachUsbDacFd(conn.fileDescriptor, deviceName)
        }
    }

    private fun isUsbAudioDevice(device: UsbDevice): Boolean {
        if (device.deviceClass == UsbConstants.USB_CLASS_AUDIO) return true
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                return true
            }
        }
        return false
    }

    fun releaseUsbConnection() {
        NativeAudioEngineBridge.detachUsbDac()
        activeUsbConnection?.close()
        activeUsbConnection = null
    }
}
