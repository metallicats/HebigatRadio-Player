package com.hebigat.radio.nativeaudio

import com.hebigat.radio.domain.model.PeqProfile
import java.nio.ByteBuffer

/**
 * JNI bridge for Hebigat's C++ bit-perfect audio & 64-bit biquad PEQ engine
 * (Google Oboe + 64-bit PEQ + FFmpeg + libusb UAC1/UAC2).
 */
object NativeAudioEngineBridge {
    val isNativeLoaded: Boolean = try {
        System.loadLibrary("hebigat_audio")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private var nativeHandle: Long = 0L

    @Synchronized
    fun ensureInitialized(): Boolean {
        if (!isNativeLoaded) return false
        if (nativeHandle == 0L) {
            nativeHandle = nativeCreate()
        }
        return nativeHandle != 0L
    }

    @Synchronized
    fun destroy() {
        if (isNativeLoaded && nativeHandle != 0L) {
            nativeDestroy(nativeHandle)
            nativeHandle = 0L
        }
    }

    fun engineVersion(): String {
        return if (isNativeLoaded) {
            nativeGetEngineVersion()
        } else {
            "Media3 ExoPlayer (JVM/Fallback)"
        }
    }

    @Synchronized
    fun configureOutput(
        exclusiveBitPerfect: Boolean,
        allowEqInBitPerfect: Boolean,
        preferredDeviceId: Int,
        outputDeviceName: String
    ) {
        if (!ensureInitialized()) return
        nativeConfigureOutput(
            nativeHandle,
            exclusiveBitPerfect,
            allowEqInBitPerfect,
            preferredDeviceId,
            outputDeviceName
        )
    }

    @Synchronized
    fun prepareSampleRate(sampleRateHz: Int, channelCount: Int = 2, bitDepth: Int = 16): Boolean {
        if (!ensureInitialized()) return false
        return nativePrepareSampleRate(nativeHandle, sampleRateHz, channelCount, bitDepth)
    }

    @Synchronized
    fun attachUsbDacFd(fd: Int, deviceName: String): Boolean {
        if (!ensureInitialized()) return false
        return nativeAttachUsbDacFd(nativeHandle, fd, deviceName)
    }

    @Synchronized
    fun detachUsbDac() {
        if (isNativeLoaded && nativeHandle != 0L) {
            nativeDetachUsbDac(nativeHandle)
        }
    }

    @Synchronized
    fun applyPeqProfile(profile: PeqProfile) {
        if (!ensureInitialized()) return
        nativeConfigurePeq(
            nativeHandle,
            profile.enabled,
            profile.preampDb,
            profile.replayGainDb
        )
        val bands = profile.bands
        val enabledArr = BooleanArray(bands.size) { bands[it].enabled }
        val typeArr = IntArray(bands.size) { bands[it].type.nativeCode }
        val freqArr = DoubleArray(bands.size) { bands[it].frequencyHz }
        val gainArr = DoubleArray(bands.size) { bands[it].gainDb }
        val qArr = DoubleArray(bands.size) { bands[it].q }
        nativeSetPeqBands(nativeHandle, enabledArr, typeArr, freqArr, gainArr, qArr)
    }

    @Synchronized
    fun resetPeqState() {
        if (isNativeLoaded && nativeHandle != 0L) {
            nativeResetPeqState(nativeHandle)
        }
    }

    @Synchronized
    fun setExternalPcmFormat(sampleRateHz: Int) {
        if (!ensureInitialized()) return
        nativeSetExternalPcmFormat(nativeHandle, sampleRateHz)
    }

    @Synchronized
    fun processDirectPcm16(
        directBuffer: ByteBuffer,
        byteOffset: Int,
        frameCount: Int,
        channelCount: Int
    ) {
        if (!isNativeLoaded || nativeHandle == 0L || !directBuffer.isDirect) return
        nativeProcessDirectPcm16(nativeHandle, directBuffer, byteOffset, frameCount, channelCount)
    }

    @Synchronized
    fun processDirectFloat(
        directBuffer: ByteBuffer,
        byteOffset: Int,
        frameCount: Int,
        channelCount: Int
    ) {
        if (!isNativeLoaded || nativeHandle == 0L || !directBuffer.isDirect) return
        nativeProcessDirectFloat(nativeHandle, directBuffer, byteOffset, frameCount, channelCount)
    }

    @Synchronized
    fun hardwareSampleRateHz(): Int {
        return if (isNativeLoaded && nativeHandle != 0L) {
            nativeGetHardwareSampleRate(nativeHandle)
        } else {
            0
        }
    }

    @Synchronized
    fun isBitPerfectActive(): Boolean {
        return if (isNativeLoaded && nativeHandle != 0L) {
            nativeIsBitPerfectActive(nativeHandle)
        } else {
            false
        }
    }

    @Synchronized
    fun pipelineSummary(): String {
        return if (isNativeLoaded && nativeHandle != 0L) {
            nativeGetPipelineSummary(nativeHandle)
        } else {
            ""
        }
    }

    private external fun nativeGetEngineVersion(): String
    private external fun nativeCreate(): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeConfigureOutput(
        handle: Long,
        exclusiveBitPerfect: Boolean,
        allowEqInBitPerfect: Boolean,
        preferredDeviceId: Int,
        outputDeviceName: String
    )
    private external fun nativePrepareSampleRate(
        handle: Long,
        sampleRateHz: Int,
        channelCount: Int,
        bitDepth: Int
    ): Boolean
    private external fun nativeAttachUsbDacFd(handle: Long, fd: Int, deviceName: String): Boolean
    private external fun nativeDetachUsbDac(handle: Long)
    private external fun nativeConfigurePeq(
        handle: Long,
        enabled: Boolean,
        preampDb: Double,
        replayGainDb: Double
    )
    private external fun nativeSetPeqBands(
        handle: Long,
        enabledArr: BooleanArray,
        typeArr: IntArray,
        freqArr: DoubleArray,
        gainArr: DoubleArray,
        qArr: DoubleArray
    )
    private external fun nativeResetPeqState(handle: Long)
    private external fun nativeSetExternalPcmFormat(handle: Long, sampleRateHz: Int)
    private external fun nativeProcessDirectPcm16(
        handle: Long,
        directBuffer: ByteBuffer,
        byteOffset: Int,
        frameCount: Int,
        channelCount: Int
    )
    private external fun nativeProcessDirectFloat(
        handle: Long,
        directBuffer: ByteBuffer,
        byteOffset: Int,
        frameCount: Int,
        channelCount: Int
    )
    private external fun nativeGetHardwareSampleRate(handle: Long): Int
    private external fun nativeIsBitPerfectActive(handle: Long): Boolean
    private external fun nativeGetPipelineSummary(handle: Long): String
}
