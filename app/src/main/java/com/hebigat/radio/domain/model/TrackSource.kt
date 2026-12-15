package com.hebigat.radio.domain.model

enum class CachePolicy {
    NONE,
    PRECACHE_NEXT,
    ALWAYS_OFFLINE
}

/**
 * Source-agnostic audio source abstraction shared across UI, Media3 service,
 * and the future C++ bit-perfect engine.
 */
sealed interface TrackSource {
    val playbackUri: String
    val isLive: Boolean
        get() = false

    data class Local(
        val uri: String,
        val filePath: String,
        val sampleRate: Int,
        val bitDepth: Int
    ) : TrackSource {
        override val playbackUri: String = uri
    }

    data class RemoteServer(
        val serverId: String,
        val trackId: String,
        val streamUrl: String,
        val cachePolicy: CachePolicy = CachePolicy.PRECACHE_NEXT
    ) : TrackSource {
        override val playbackUri: String = streamUrl
    }

    data class LiveRadio(
        val stationUrl: String,
        val apiBaseUrl: String,
        override val isLive: Boolean = true
    ) : TrackSource {
        override val playbackUri: String = stationUrl
    }
}
