package com.hebigat.radio.domain.dsp

import com.hebigat.radio.domain.model.BiquadFilterType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoEqParserTest {

    @Test
    fun parse_standardAutoEqTxt_extractsPreampAndBiquadFilters() {
        val sampleAutoEq = """
            # Sennheiser HD 650 AutoEQ Profile
            Preamp: -6.4 dB
            Filter 1: ON LSC Fc 105 Hz Gain 6.5 dB Q 0.70
            Filter 2: ON PK Fc 1850 Hz Gain -3.4 dB Q 1.85
            Filter 3: OFF PK Fc 4200 Hz Gain 1.8 dB Q 2.40
            Filter 4: ON HSC Fc 10000 Hz Gain 2.1 dB Q 0.71
        """.trimIndent()

        val profile = AutoEqParser.parse("HD 650", sampleAutoEq).getOrThrow()

        assertEquals("HD 650", profile.name)
        assertTrue(profile.enabled)
        assertEquals(-6.4, profile.preampDb, 0.001)
        assertEquals(4, profile.bands.size)

        val b1 = profile.bands[0]
        assertTrue(b1.enabled)
        assertEquals(BiquadFilterType.LOW_SHELF, b1.type)
        assertEquals(105.0, b1.frequencyHz, 0.001)
        assertEquals(6.5, b1.gainDb, 0.001)
        assertEquals(0.70, b1.q, 0.001)

        val b2 = profile.bands[1]
        assertEquals(BiquadFilterType.PEAKING, b2.type)
        assertEquals(1850.0, b2.frequencyHz, 0.001)
        assertEquals(-3.4, b2.gainDb, 0.001)

        val b3 = profile.bands[2]
        assertFalse(b3.enabled)

        val b4 = profile.bands[3]
        assertEquals(BiquadFilterType.HIGH_SHELF, b4.type)
        assertEquals(10000.0, b4.frequencyHz, 0.001)
        assertEquals(3, profile.activeBandCount)
    }

    @Test
    fun parse_invalidContent_returnsFailure() {
        val result = AutoEqParser.parse("Broken", "Not an AutoEQ file at all")
        assertTrue(result.isFailure)
    }
}
