package com.hebigat.radio.domain.model

/**
 * ReChord-style real-time signal path representation:
 * Source Format -> Decoder -> DSP Status -> Output Device & Hardware Sample Rate.
 */
data class AudioPipelineState(
    val sourceFormat: String = "Idle",
    val decoder: String = "Media3 ExoPlayer",
    val dspStatus: String = "Bypassed",
    val outputDevice: String = "Android AudioTrack",
    val hardwareSampleRateHz: Int = 0,
    val isBitPerfect: Boolean = false
) {
    fun toSignalPathSummary(): String {
        val outputLabel = if (hardwareSampleRateHz > 0) {
            val khz = hardwareSampleRateHz / 1000.0
            val formatted = if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else "%.1f kHz".format(khz)
            "$outputDevice ($formatted)"
        } else {
            outputDevice
        }
        return "$sourceFormat -> $decoder -> $dspStatus -> $outputLabel"
    }
}
