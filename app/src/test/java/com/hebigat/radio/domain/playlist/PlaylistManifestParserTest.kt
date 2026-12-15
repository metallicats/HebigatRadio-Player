package com.hebigat.radio.domain.playlist

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistManifestParserTest {

    @Test
    fun parse_jsonExtractorManifest_extractsTracksAndFormats() {
        val jsonManifest = """
            {
              "name": "90s Chill Mix",
              "tracks": [
                {
                  "title": "Porcelain",
                  "artist": "Moby",
                  "album": "Play",
                  "duration_seconds": 241,
                  "download_url": "https://cdn.example.com/tracks/porcelain.flac",
                  "mime_type": "audio/flac"
                },
                {
                  "title": "Glory Box",
                  "artist": "Portishead",
                  "url": "https://cdn.example.com/tracks/glory_box.mp3"
                }
              ]
            }
        """.trimIndent()

        val playlist = PlaylistManifestParser.parse(jsonManifest).getOrThrow()
        assertEquals("90s Chill Mix", playlist.name)
        assertEquals(2, playlist.tracks.size)
        assertEquals("flac", playlist.tracks[0].fileExtension)
        assertEquals(241_000L, playlist.tracks[0].durationMs)
        assertEquals("mp3", playlist.tracks[1].fileExtension)
    }

    @Test
    fun parse_m3uManifest_extractsExtInfMetadataAndUrls() {
        val m3u = """
            #EXTM3U
            #PLAYLIST:Late Night Synth
            #EXTINF:258,Kavinsky - Nightcall
            https://cdn.example.com/audio/nightcall.flac
            #EXTINF:220,College - A Real Hero
            https://cdn.example.com/audio/real_hero.opus
        """.trimIndent()

        val playlist = PlaylistManifestParser.parse(m3u).getOrThrow()
        assertEquals("Late Night Synth", playlist.name)
        assertEquals(2, playlist.tracks.size)
        assertEquals("Kavinsky", playlist.tracks[0].artist)
        assertEquals("Nightcall", playlist.tracks[0].title)
        assertEquals(258_000L, playlist.tracks[0].durationMs)
        assertEquals("opus", playlist.tracks[1].fileExtension)
    }
}
