package com.hebigat.radio.data.subwave

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectBackoffPolicyTest {

    @Test
    fun backoffProgression_doublesUntilCap_andResets() {
        val policy = ReconnectBackoffPolicy(
            initialDelayMs = 1_000L,
            maxDelayMs = 30_000L,
            multiplier = 2
        )

        assertEquals(1_000L, policy.nextDelayMs())
        assertEquals(1, policy.currentAttempt)
        assertEquals(2_000L, policy.nextDelayMs())
        assertEquals(4_000L, policy.nextDelayMs())
        assertEquals(8_000L, policy.nextDelayMs())
        assertEquals(16_000L, policy.nextDelayMs())
        assertEquals(30_000L, policy.nextDelayMs())
        assertEquals(30_000L, policy.nextDelayMs())

        policy.reset()
        assertEquals(0, policy.currentAttempt)
        assertEquals(1_000L, policy.nextDelayMs())
    }
}
