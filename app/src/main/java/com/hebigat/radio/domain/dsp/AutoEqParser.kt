package com.hebigat.radio.domain.dsp

import com.hebigat.radio.domain.model.BiquadFilterType
import com.hebigat.radio.domain.model.PeqBand
import com.hebigat.radio.domain.model.PeqProfile

/**
 * Parser for standard AutoEQ / EqualizerAPO ParametricEQ `.txt` files.
 *
 * Supported lines:
 * - `Preamp: -6.2 dB`
 * - `Filter 1: ON LSC Fc 105 Hz Gain 6.5 dB Q 0.70`
 * - `Filter 2: ON PK Fc 1850 Hz Gain -3.4 dB Q 1.85`
 * - `Filter 3: OFF HSC Fc 10000 Hz Gain 2.0 dB Q 0.71`
 */
object AutoEqParser {

    private val PREAMP_REGEX = Regex(
        pattern = """^Preamp:\s*([+-]?\d+(?:\.\d+)?)\s*dB""",
        option = RegexOption.IGNORE_CASE
    )

    private val FILTER_REGEX = Regex(
        pattern = """^Filter\s*(\d+):\s*(ON|OFF)\s+([A-Za-z_]+)\s+Fc\s+([+-]?\d+(?:\.\d+)?)\s*Hz\s+Gain\s+([+-]?\d+(?:\.\d+)?)\s*dB(?:\s+Q\s+([+-]?\d+(?:\.\d+)?))?""",
        option = RegexOption.IGNORE_CASE
    )

    fun parse(profileName: String, content: String): Result<PeqProfile> = runCatching {
        val lines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()

        require(lines.isNotEmpty()) { "AutoEQ file is empty." }

        var preampDb = 0.0
        val bands = mutableListOf<PeqBand>()

        for (line in lines) {
            val preampMatch = PREAMP_REGEX.find(line)
            if (preampMatch != null) {
                preampDb = preampMatch.groupValues[1].toDouble()
                continue
            }

            val filterMatch = FILTER_REGEX.find(line)
            if (filterMatch != null) {
                val filterId = filterMatch.groupValues[1].toIntOrNull() ?: (bands.size + 1)
                val isEnabled = filterMatch.groupValues[2].equals("ON", ignoreCase = true)
                val typeToken = filterMatch.groupValues[3]
                val filterType = BiquadFilterType.fromAutoEqToken(typeToken) ?: continue
                val freqHz = filterMatch.groupValues[4].toDouble()
                val gainDb = filterMatch.groupValues[5].toDouble()
                val qValue = filterMatch.groupValues[6].takeIf { it.isNotBlank() }?.toDouble()
                    ?: if (filterType == BiquadFilterType.PEAKING) 1.41 else 0.707

                if (freqHz in 10.0..96_000.0 && qValue > 0.05) {
                    bands.add(
                        PeqBand(
                            id = filterId,
                            enabled = isEnabled,
                            type = filterType,
                            frequencyHz = freqHz.coerceIn(10.0, 24_000.0),
                            gainDb = gainDb.coerceIn(-24.0, 24.0),
                            q = qValue.coerceIn(0.1, 20.0)
                        )
                    )
                }
            }
        }

        require(bands.isNotEmpty()) {
            "No valid AutoEQ Filter lines found in profile."
        }

        PeqProfile(
            name = profileName.trim().ifBlank { "Imported AutoEQ" },
            enabled = true,
            preampDb = preampDb.coerceIn(-24.0, 24.0),
            replayGainDb = 0.0,
            bands = bands
        )
    }
}
