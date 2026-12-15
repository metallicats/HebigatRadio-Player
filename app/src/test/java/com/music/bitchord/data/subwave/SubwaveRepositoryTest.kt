package com.music.bitchord.data.subwave

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SubwaveRepositoryTest {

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
    fun apiNowPlaying_session_postRequest_pollRequest_andFlacResolution_workEndToEnd() = runTest {
        var capturedRequestBody = ""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/now-playing" -> MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                            """
                            {
                              "nowPlaying": {
                                "title": "Choosin' Texas",
                                "artist": "Ella Langley",
                                "album": "Choosin' Texas",
                                "subsonic_id": "abc123"
                              },
                              "dj": {"name": "Marianne", "station": "Hebigat Radio"},
                              "activeShow": {"name": "Daily Global Top Tracks"},
                              "streamOnline": true,
                              "stream": {"mount": "/stream.mp3", "format": "mp3", "flacEnabled": true}
                            }
                            """.trimIndent()
                        )
                    "/api/session" -> MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                            """
                            {
                              "session": {"id": "sess_1", "show": "Daily Global Top Tracks"},
                              "messages": [
                                {"role": "dj", "text": "Welcome to Hebigat Radio!", "t": "20:00"}
                              ]
                            }
                            """.trimIndent()
                        )
                    "/api/request" -> {
                        capturedRequestBody = request.body.readUtf8()
                        MockResponse()
                            .setHeader("Content-Type", "application/json")
                            .setBody("""{"success":true,"pending":true,"requestId":"req-42"}""")
                    }
                    "/api/request/req-42" -> MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                            """{"success":true,"status":"resolved","ack":"Got it! Playing next.","track":{"title":"90s Hit","artist":"Artist"},"queuePosition":1}"""
                        )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val baseUrl = server.url("/").toString().trimEnd('/')
        val repo = SubwaveRepositoryImpl()

        val np = repo.fetchNowPlaying(baseUrl).getOrThrow()
        assertEquals("Choosin' Texas", np.title)
        assertEquals("Ella Langley", np.artist)
        assertEquals("$baseUrl/api/cover/abc123", np.artworkUrl)
        assertTrue(np.stationBadge.contains("Hebigat Radio"))

        val session = repo.fetchSession(baseUrl).getOrThrow()
        assertEquals(1, session.entries.size)
        assertEquals("Welcome to Hebigat Radio!", session.entries.first().message)

        val req = repo.submitDjRequest(baseUrl, "Play upbeat 90s").getOrThrow()
        assertTrue(req.accepted)
        assertTrue(req.pending)
        assertEquals("req-42", req.requestId)
        assertTrue(capturedRequestBody.contains("\"text\":\"Play upbeat 90s\""))

        val poll = repo.pollDjRequest(baseUrl, "req-42").getOrThrow()
        assertTrue(poll.accepted)
        assertEquals("resolved", poll.status)
        assertEquals(1, poll.queuePosition)
        assertTrue(poll.statusMessage.contains("Got it! Playing next."))

        val stream = repo.resolveStreamUrl(baseUrl, StreamQualityPreference.AUTO_FLAC_FALLBACK).getOrThrow()
        assertEquals("$baseUrl/stream.flac", stream.streamUrl)
        assertEquals("audio/flac", stream.mimeType)
    }

    @Test
    fun backoffPolicy_doublesAndCapsAt30s() {
        val policy = ReconnectBackoffPolicy()
        assertEquals(1_000L, policy.nextDelayMs())
        assertEquals(2_000L, policy.nextDelayMs())
        assertEquals(4_000L, policy.nextDelayMs())
        assertEquals(8_000L, policy.nextDelayMs())
        assertEquals(16_000L, policy.nextDelayMs())
        assertEquals(30_000L, policy.nextDelayMs())
        policy.reset()
        assertEquals(1_000L, policy.nextDelayMs())
    }
}
