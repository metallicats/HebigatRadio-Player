package com.hebigat.radio.domain.model

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUri: String? = null,
    val folderPath: String = "",
    val mimeType: String = "",
    val source: TrackSource,
    val isCached: Boolean = false
) {
    val isLive: Boolean
        get() = source.isLive

    val formatBadge: String
        get() {
            val codec = when {
                mimeType.contains("flac", ignoreCase = true) -> "FLAC"
                mimeType.contains("alac", ignoreCase = true) -> "ALAC"
                mimeType.contains("wav", ignoreCase = true) -> "WAV"
                mimeType.contains("opus", ignoreCase = true) -> "OPUS"
                mimeType.contains("mpeg", ignoreCase = true) || mimeType.contains("mp3", ignoreCase = true) -> "MP3"
                mimeType.contains("aac", ignoreCase = true) || mimeType.contains("mp4", ignoreCase = true) -> "AAC"
                mimeType.contains("ogg", ignoreCase = true) -> "OGG"
                else -> "AUDIO"
            }
            return when (val src = source) {
                is TrackSource.Local -> {
                    val khz = if (src.sampleRate > 0) {
                        val value = src.sampleRate / 1000.0
                        if (value % 1.0 == 0.0) "${value.toInt()} kHz" else "%.1f kHz".format(value)
                    } else null
                    val bits = if (src.bitDepth > 0) "${src.bitDepth}-bit" else null
                    listOfNotNull(codec, bits, khz).joinToString(" • ")
                }
                is TrackSource.RemoteServer -> "$codec • SERVER"
                is TrackSource.LiveRadio -> "LIVE RADIO"
            }
        }
}
