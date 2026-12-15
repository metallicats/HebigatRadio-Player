package com.hebigat.radio.data.cache

import com.hebigat.radio.domain.model.CachePolicy
import com.hebigat.radio.domain.model.Track
import com.hebigat.radio.domain.model.TrackSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SmartTrackCacheManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun precacheUpcoming_cachesNextTwoRemoteTracks_andResolvesLocalFileUri() = runTest {
        val requestedUrls = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedUrls.add(request.url.toString())
            respond(
                content = byteArrayOf(1, 2, 3, 4, 5, 6),
                status = HttpStatusCode.OK
            )
        }
        val cachedCallbacks = mutableListOf<String>()

        val manager = SmartTrackCacheManager(
            cacheRootDir = tempFolder.newFolder("track_cache"),
            httpClient = HttpClient(engine),
            onTrackCached = { id, path ->
                if (path != null) cachedCallbacks.add(id)
            }
        )

        val queue = (0..3).map { idx ->
            Track(
                id = "remote:srv:$idx",
                title = "Track $idx",
                artist = "Artist",
                album = "Album",
                durationMs = 120_000L,
                mimeType = "audio/flac",
                source = TrackSource.RemoteServer(
                    serverId = "srv",
                    trackId = "$idx",
                    streamUrl = "https://music.example.com/stream/$idx",
                    cachePolicy = CachePolicy.PRECACHE_NEXT
                )
            )
        }

        // Playing index 0 -> should pre-cache index 1 and index 2 (not 0 or 3)
        manager.precacheUpcoming(queue, currentIndex = 0, lookahead = 2)

        assertEquals(2, requestedUrls.size)
        assertTrue(requestedUrls.contains("https://music.example.com/stream/1"))
        assertTrue(requestedUrls.contains("https://music.example.com/stream/2"))
        assertEquals(listOf("remote:srv:1", "remote:srv:2"), cachedCallbacks)

        // Cached track resolves to local file:// URI; uncached track resolves to HTTP streamUrl
        assertTrue(manager.resolvePlaybackUri(queue[1]).startsWith("file:"))
        assertEquals("https://music.example.com/stream/3", manager.resolvePlaybackUri(queue[3]))
    }
}
