package com.music.bitchord.data.subwave

/**
 * Exponential backoff policy for automatic Icecast stream reconnection on network drop.
 * Sequence with defaults: 1s -> 2s -> 4s -> 8s -> 16s -> 30s (capped).
 */
class ReconnectBackoffPolicy(
    private val initialDelayMs: Long = 1_000L,
    private val maxDelayMs: Long = 30_000L,
    private val multiplier: Int = 2
) {
    private var attempt: Int = 0

    val currentAttempt: Int
        get() = attempt

    fun nextDelayMs(): Long {
        val current = attempt
        attempt += 1
        var delay = initialDelayMs
        repeat(current) {
            delay = (delay * multiplier).coerceAtMost(maxDelayMs)
        }
        return delay.coerceAtMost(maxDelayMs)
    }

    fun reset() {
        attempt = 0
    }
}
