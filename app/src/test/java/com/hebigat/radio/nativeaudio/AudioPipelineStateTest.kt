package com.hebigat.radio.nativeaudio

import com.hebigat.radio.domain.model.PeqProfile
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPipelineStateTest {

    @Test
    fun buildPipelineState_formatsBitPerfectSignalPathClearly() {
        val dac = UsbDacState(
            isConnected = true,
            deviceName = "Chord Mojo 2",
            supportsAndroid14BitPerfect = true
        )
        val decision = AudioRoutingPolicy.evaluate(
            sourceSampleRateHz = 96_000,
            previousHardwareRateHz = 44_100,
            dacState = dac,
            exclusiveBitPerfectEnabled = true,
            allowEqOverride = false,
            nativeEngineLoaded = true
        )

        val pipeline = AudioRoutingPolicy.buildPipelineState(
            sourceFormat = "FLAC • 24-bit • 96 kHz",
            decoderLabel = "Hebigat C++ Engine (Oboe + 64-bit PEQ)",
            dacState = dac,
            decision = decision,
            peqProfile = PeqProfile.harmanWarmPreset()
        )

        val summary = pipeline.toSignalPathSummary()
        assertTrue(pipeline.isBitPerfect)
        assertTrue(summary.contains("FLAC • 24-bit • 96 kHz"))
        // Bit-Perfect priority auto-bypasses active PEQ unless overridden
        assertTrue(summary.contains("DSP Bypassed (Bit-Perfect)"))
        assertTrue(summary.contains("Chord Mojo 2 • Android 14 BIT_PERFECT (96 kHz)"))
    }

    @Test
    fun buildPipelineState_shows64BitPeqWhenEnabledInStandardOrOverrideMode() {
        val dac = UsbDacState(isConnected = false, deviceName = "Oboe Audio")
        val decision = AudioRoutingPolicy.evaluate(
            sourceSampleRateHz = 48_000,
            previousHardwareRateHz = 48_000,
            dacState = dac,
            exclusiveBitPerfectEnabled = false,
            allowEqOverride = false,
            nativeEngineLoaded = true
        )

        val pipeline = AudioRoutingPolicy.buildPipelineState(
            sourceFormat = "FLAC • 16-bit • 48 kHz",
            decoderLabel = "Hebigat C++ Engine (Oboe + 64-bit PEQ)",
            dacState = dac,
            decision = decision,
            peqProfile = PeqProfile.harmanWarmPreset()
        )

        assertTrue(pipeline.toSignalPathSummary().contains("64-bit PEQ: Harman Target (5 bands)"))
    }
}
