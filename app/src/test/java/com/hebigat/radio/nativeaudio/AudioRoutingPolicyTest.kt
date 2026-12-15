package com.hebigat.radio.nativeaudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioRoutingPolicyTest {

    @Test
    fun usbDacConnected_andExclusiveOn_usesBitPerfectAndBypassesDspByDefault() {
        val dac = UsbDacState(
            isConnected = true,
            deviceName = "FiiO KA13",
            audioDeviceId = 12,
            supportsAndroid14BitPerfect = true
        )

        val decision = AudioRoutingPolicy.evaluate(
            sourceSampleRateHz = 192_000,
            previousHardwareRateHz = 44_100,
            dacState = dac,
            exclusiveBitPerfectEnabled = true,
            allowEqOverride = false,
            nativeEngineLoaded = true
        )

        assertEquals(OutputRoutingMode.ANDROID_14_BIT_PERFECT, decision.routingMode)
        assertTrue(decision.isBitPerfect)
        assertTrue(decision.bypassDsp)
        assertEquals(192_000, decision.targetSampleRateHz)
        assertTrue(decision.requiresStreamTearDown)
    }

    @Test
    fun usbDacConnected_withEqOverride_keepsBitPerfectAndAllowsDsp() {
        val dac = UsbDacState(
            isConnected = true,
            deviceName = "Mojo 2",
            supportsAndroid14BitPerfect = false
        )

        val decision = AudioRoutingPolicy.evaluate(
            sourceSampleRateHz = 96_000,
            previousHardwareRateHz = 96_000,
            dacState = dac,
            exclusiveBitPerfectEnabled = true,
            allowEqOverride = true,
            nativeEngineLoaded = true
        )

        assertEquals(OutputRoutingMode.USB_DAC_EXCLUSIVE, decision.routingMode)
        assertTrue(decision.isBitPerfect)
        assertFalse(decision.bypassDsp)
        assertFalse(decision.requiresStreamTearDown)
    }

    @Test
    fun switchingFrom96kFlacTo44kLiveRadio_triggersTearDown() {
        val dac = UsbDacState(isConnected = true, deviceName = "USB DAC")
        val decision = AudioRoutingPolicy.evaluate(
            sourceSampleRateHz = 44_100,
            previousHardwareRateHz = 96_000,
            dacState = dac,
            exclusiveBitPerfectEnabled = true,
            allowEqOverride = false,
            nativeEngineLoaded = true
        )

        assertTrue(decision.requiresStreamTearDown)
        assertEquals(44_100, decision.targetSampleRateHz)
    }
}
