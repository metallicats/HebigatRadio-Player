package com.hebigat.radio.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class BiquadFilterType(val nativeCode: Int, val shortLabel: String) {
    PEAKING(0, "PK"),
    LOW_SHELF(1, "LSC"),
    HIGH_SHELF(2, "HSC");

    companion object {
        fun fromAutoEqToken(token: String): BiquadFilterType? = when (token.uppercase()) {
            "PK", "PEAK", "PEAKING" -> PEAKING
            "LS", "LSC", "LOW_SHELF" -> LOW_SHELF
            "HS", "HSC", "HIGH_SHELF" -> HIGH_SHELF
            else -> null
        }
    }
}

@Serializable
data class PeqBand(
    val id: Int,
    val enabled: Boolean = true,
    val type: BiquadFilterType = BiquadFilterType.PEAKING,
    val frequencyHz: Double,
    val gainDb: Double,
    val q: Double = 1.41
)

@Serializable
data class PeqProfile(
    val name: String = "Flat",
    val enabled: Boolean = false,
    val preampDb: Double = 0.0,
    val replayGainDb: Double = 0.0,
    val bands: List<PeqBand> = defaultBands()
) {
    val activeBandCount: Int
        get() = bands.count { it.enabled && kotlin.math.abs(it.gainDb) > 0.001 }

    companion object {
        fun defaultBands(): List<PeqBand> = listOf(
            PeqBand(id = 1, enabled = true, type = BiquadFilterType.LOW_SHELF, frequencyHz = 105.0, gainDb = 0.0, q = 0.70),
            PeqBand(id = 2, enabled = true, type = BiquadFilterType.PEAKING, frequencyHz = 250.0, gainDb = 0.0, q = 1.41),
            PeqBand(id = 3, enabled = true, type = BiquadFilterType.PEAKING, frequencyHz = 1000.0, gainDb = 0.0, q = 1.41),
            PeqBand(id = 4, enabled = true, type = BiquadFilterType.PEAKING, frequencyHz = 3500.0, gainDb = 0.0, q = 1.41),
            PeqBand(id = 5, enabled = true, type = BiquadFilterType.HIGH_SHELF, frequencyHz = 10000.0, gainDb = 0.0, q = 0.70)
        )

        fun harmanWarmPreset(): PeqProfile = PeqProfile(
            name = "Harman Target",
            enabled = true,
            preampDb = -5.5,
            replayGainDb = 0.0,
            bands = listOf(
                PeqBand(id = 1, enabled = true, type = BiquadFilterType.LOW_SHELF, frequencyHz = 105.0, gainDb = 5.5, q = 0.70),
                PeqBand(id = 2, enabled = true, type = BiquadFilterType.PEAKING, frequencyHz = 220.0, gainDb = -1.8, q = 1.20),
                PeqBand(id = 3, enabled = true, type = BiquadFilterType.PEAKING, frequencyHz = 1800.0, gainDb = 2.2, q = 1.60),
                PeqBand(id = 4, enabled = true, type = BiquadFilterType.PEAKING, frequencyHz = 3200.0, gainDb = -2.4, q = 2.10),
                PeqBand(id = 5, enabled = true, type = BiquadFilterType.HIGH_SHELF, frequencyHz = 10000.0, gainDb = 1.5, q = 0.70)
            )
        )
    }
}
