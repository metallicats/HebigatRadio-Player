package com.hebigat.radio.nativeaudio

import com.hebigat.radio.domain.model.AudioPipelineState
import com.hebigat.radio.domain.model.PeqProfile

enum class OutputRoutingMode {
    ANDROID_AUDIO_TRACK,
    OBOE_SHARED,
    ANDROID_14_BIT_PERFECT,
    USB_DAC_EXCLUSIVE
}

data class UsbDacState(
    val isConnected: Boolean = false,
    val deviceName: String = "Internal Speaker / AudioTrack",
    val audioDeviceId: Int = 0,
    val routingMode: OutputRoutingMode = OutputRoutingMode.ANDROID_AUDIO_TRACK,
    val negotiatedSampleRateHz: Int = 0,
    val supportsAndroid14BitPerfect: Boolean = false
)

data class RoutingDecision(
    val routingMode: OutputRoutingMode,
    val isBitPerfect: Boolean,
    val bypassDsp: Boolean,
    val targetSampleRateHz: Int,
    val requiresStreamTearDown: Boolean
)

/**
 * Pure Kotlin hardware routing policy enforcing AGENTS.md Section 5 rules:
 * 1. Bit-Perfect Priority: USB DAC + Exclusive Mode ON -> match source sample rate (44.1kHz-384kHz)
 *    and automatically bypass software EQ unless explicitly overridden.
 * 2. Sample Rate Tear-Down: Any switch between differing sample rates triggers a clean drain/re-init.
 */
object AudioRoutingPolicy {

    const val MIN_BIT_PERFECT_RATE_HZ = 44_100
    const val MAX_BIT_PERFECT_RATE_HZ = 384_000

    fun evaluate(
        sourceSampleRateHz: Int,
        previousHardwareRateHz: Int,
        dacState: UsbDacState,
        exclusiveBitPerfectEnabled: Boolean,
        allowEqOverride: Boolean,
        nativeEngineLoaded: Boolean
    ): RoutingDecision {
        val clampedRate = when {
            sourceSampleRateHz <= 0 -> MIN_BIT_PERFECT_RATE_HZ
            else -> sourceSampleRateHz.coerceIn(MIN_BIT_PERFECT_RATE_HZ, MAX_BIT_PERFECT_RATE_HZ)
        }

        val bitPerfectRequested = exclusiveBitPerfectEnabled && dacState.isConnected
        val routingMode = when {
            bitPerfectRequested && dacState.supportsAndroid14BitPerfect ->
                OutputRoutingMode.ANDROID_14_BIT_PERFECT
            bitPerfectRequested ->
                OutputRoutingMode.USB_DAC_EXCLUSIVE
            nativeEngineLoaded ->
                OutputRoutingMode.OBOE_SHARED
            else ->
                OutputRoutingMode.ANDROID_AUDIO_TRACK
        }

        val isBitPerfect = routingMode == OutputRoutingMode.ANDROID_14_BIT_PERFECT ||
            routingMode == OutputRoutingMode.USB_DAC_EXCLUSIVE
        val bypassDsp = if (isBitPerfect) !allowEqOverride else false
        val requiresTearDown = previousHardwareRateHz > 0 && previousHardwareRateHz != clampedRate

        return RoutingDecision(
            routingMode = routingMode,
            isBitPerfect = isBitPerfect,
            bypassDsp = bypassDsp,
            targetSampleRateHz = clampedRate,
            requiresStreamTearDown = requiresTearDown
        )
    }

    fun buildPipelineState(
        sourceFormat: String,
        decoderLabel: String,
        dacState: UsbDacState,
        decision: RoutingDecision,
        peqProfile: PeqProfile = PeqProfile()
    ): AudioPipelineState {
        val dspLabel = when {
            decision.isBitPerfect && decision.bypassDsp -> "DSP Bypassed (Bit-Perfect)"
            peqProfile.enabled -> "64-bit PEQ: ${peqProfile.name} (${peqProfile.activeBandCount} bands)"
            decision.isBitPerfect && !decision.bypassDsp -> "DSP Override Ready (PEQ Off)"
            else -> "Bypassed"
        }

        val outputLabel = when (decision.routingMode) {
            OutputRoutingMode.ANDROID_14_BIT_PERFECT -> "${dacState.deviceName} • Android 14 BIT_PERFECT"
            OutputRoutingMode.USB_DAC_EXCLUSIVE -> "${dacState.deviceName} • USB Exclusive"
            OutputRoutingMode.OBOE_SHARED -> "${dacState.deviceName} • Oboe"
            OutputRoutingMode.ANDROID_AUDIO_TRACK -> dacState.deviceName
        }

        return AudioPipelineState(
            sourceFormat = sourceFormat,
            decoder = decoderLabel,
            dspStatus = dspLabel,
            outputDevice = outputLabel,
            hardwareSampleRateHz = decision.targetSampleRateHz,
            isBitPerfect = decision.isBitPerfect
        )
    }
}
