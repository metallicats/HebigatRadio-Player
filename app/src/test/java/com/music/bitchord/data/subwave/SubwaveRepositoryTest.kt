package com.music.bitchord.data.subwave

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import kotlinx.coroutines.test.runTest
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
    fun nowPlaying_session_request_andFlacFallback_workEndToEnd() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/now-playing" -> MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                            """{"title":"Midnight City","artist":"M83","artwork_url":"/art/1.jpg","station_name":"HEBIGAT FM","is_live":true}"""
                        )
                    "/session" -> MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody(
                            """{"station":"HEBIGAT FM","dj_name":"DJ Hebigat","transcript":[{"id":"1","speaker":"DJ Hebigat","message":"Live lossless broadcast!","timestamp":"19:00"}]}"""
                        )
                    "/request" -> MockResponse()
                        .setHeader("Content-Type", "application/json")
                        .setBody("""{"accepted":true,"reply":"Queued 90s upbeat track!","queue_position":1}""")
                    "/stream.flac" -> MockResponse().setResponseCode(200)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val baseUrl = server.url("/").toString().trimEnd('/')
        val repo = SubwaveRepositoryImpl()

        val np = repo.fetchNowPlaying(baseUrl).getOrThrow()
        assertEquals("Midnight City", np.title)
        assertEquals("M83", np.artist)
        assertEquals("$baseUrl/art/1.jpg", np.artworkUrl)

        val session = repo.fetchSession(baseUrl).getOrThrow()
        assertEquals("DJ Hebigat", session.djName)
        assertEquals(1, session.entries.size)

        val req = repo.submitDjRequest(baseUrl, "Play upbeat 90s").getOrThrow()
        assertTrue(req.accepted)
        assertEquals(1, req.queuePosition)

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
