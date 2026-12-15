package com.music.bitchord.data.mediaserver

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaServerClientsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun openSubsonic_pingAndFetchTracks_buildsRawStreamUrl() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when {
                    request.path?.startsWith("/rest/ping.view") == true -> MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody("""{"subsonic-response":{"status":"ok","version":"1.16.1"}}""")
                    request.path?.startsWith("/rest/search3.view") == true -> MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                            """{"subsonic-response":{"status":"ok","searchResult3":{"song":[{"id":"s1","title":"Teardrop","artist":"Massive Attack","album":"Mezzanine","duration":330,"coverArt":"al1","contentType":"audio/flac","samplingRate":96000,"bitDepth":24}]}}}"""
                        )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val baseUrl = server.url("/").toString().trimEnd('/')
        val client = OpenSubsonicClient()
        assertTrue(client.ping(baseUrl, "alice", "secret").isSuccess)

        val tracks = client.fetchTracks("srv1", baseUrl, "alice", "secret").getOrThrow()
        assertEquals(1, tracks.size)
        assertEquals("Teardrop", tracks[0].title)
        assertEquals("FLAC • 24-bit • 96 kHz", tracks[0].formatBadge)
        assertTrue(tracks[0].streamUrl.contains("/rest/stream.view?id=s1&format=raw"))
    }

    @Test
    fun jellyfin_authenticateFetchTracks_andSmartCacheNextTwo() = runTest {
        val downloadedPaths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/Users/AuthenticateByName" -> MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody("""{"AccessToken":"tok123","User":{"Id":"u1"}}""")
                    path.startsWith("/Users/u1/Items") -> MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                            """{"Items":[{"Id":"i0","Name":"Track 0","Artists":["Artist"],"Album":"Alb","RunTimeTicks":1200000000,"MediaSources":[{"Container":"flac","MediaStreams":[{"Type":"Audio","Codec":"flac","SampleRate":44100,"BitDepth":16}]}]},{"Id":"i1","Name":"Track 1","Artists":["Artist"],"Album":"Alb","RunTimeTicks":1200000000},{"Id":"i2","Name":"Track 2","Artists":["Artist"],"Album":"Alb","RunTimeTicks":1200000000},{"Id":"i3","Name":"Track 3","Artists":["Artist"],"Album":"Alb","RunTimeTicks":1200000000}]}"""
                        )
                    path.contains("/Download") -> {
                        downloadedPaths.add(path)
                        MockResponse().setBody("FLACDATA")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val baseUrl = server.url("/").toString().trimEnd('/')
        val jf = JellyfinClient()
        val auth = jf.authenticate(baseUrl, "bob", "pw").getOrThrow()
        val tracks = jf.fetchTracks("srv2", baseUrl, auth.userId, auth.accessToken).getOrThrow()
        assertEquals(4, tracks.size)

        val cache = SmartTrackCacheManager(cacheRootDir = tempFolder.newFolder("cache"))
        cache.precacheUpcoming(tracks, currentIndex = 0, lookahead = 2)

        assertEquals(2, downloadedPaths.size)
        assertTrue(cache.isCached(tracks[1]))
        assertTrue(cache.isCached(tracks[2]))
        assertTrue(cache.resolvePlaybackUri(tracks[1]).startsWith("file:"))
        assertEquals(tracks[3].streamUrl, cache.resolvePlaybackUri(tracks[3]))
    }
}
