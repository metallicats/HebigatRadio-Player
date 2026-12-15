package com.hebigat.radio.domain

import com.hebigat.radio.domain.model.CachePolicy
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackSourceTest {

    @Test
    fun localSource_isNotLive_andFormatsBadge() {
        val track = Track(
            id = "local:1",
            title = "Test Track",
            artist = "Artist",
            album = "Album",
            durationMs = 180_000L,
            mimeType = "audio/flac",
            source = TrackSource.Local(
                uri = "content://media/external/audio/media/1",
                filePath = "/storage/emulated/0/Music/test.flac",
                sampleRate = 96_000,
                bitDepth = 24
            )
        )

        assertFalse(track.isLive)
        assertEquals("FLAC • 24-bit • 96 kHz", track.formatBadge)
    }

    @Test
    fun remoteServerSource_usesStreamUrl_andIsNotLive() {
        val source = TrackSource.RemoteServer(
            serverId = "srv-1",
            trackId = "trk-42",
            streamUrl = "https://music.example.com/stream/42",
            cachePolicy = CachePolicy.PRECACHE_NEXT
        )

        assertFalse(source.isLive)
        assertEquals("https://music.example.com/stream/42", source.playbackUri)
    }

    @Test
    fun liveRadioSource_defaultsToLiveTrue() {
        val source = TrackSource.LiveRadio(
            stationUrl = "https://radio.example.com/stream.flac",
            apiBaseUrl = "https://radio.example.com"
        )

        assertTrue(source.isLive)
        assertEquals("https://radio.example.com/stream.flac", source.playbackUri)
    }
}
