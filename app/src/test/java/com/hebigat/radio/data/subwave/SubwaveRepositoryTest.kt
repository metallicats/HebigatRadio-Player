package com.hebigat.radio.data.subwave

import com.hebigat.radio.domain.model.StreamQualityPreference
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubwaveRepositoryTest {

    private fun createClient(engine: MockEngine): HttpClient {
        return HttpClient(engine) {
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        isLenient = true
                    }
                )
            }
        }
    }

    @Test
    fun fetchNowPlaying_andSession_andSubmitRequest_parseResponses() = runTest {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/now-playing" -> respond(
                    content = """
                        {
                          "title": "Midnight City",
                          "artist": "M83",
                          "artwork_url": "/art/123.jpg",
                          "station_name": "HEBIGAT FM",
                          "is_live": true
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders
                )
                "/session" -> respond(
                    content = """
                        {
                          "station": "HEBIGAT FM",
                          "dj_name": "DJ Nova",
                          "transcript": [
                            {
                              "id": "t1",
                              "speaker": "DJ Nova",
                              "message": "Spinning synthwave classics tonight!",
                              "timestamp": "16:20"
                            }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders
                )
                "/request" -> {
                    assertEquals(HttpMethod.Post, request.method)
                    respond(
                        content = """
                            {
                              "accepted": true,
                              "reply": "Queued up some 90s house for you!",
                              "queue_position": 2
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val repo = SubwaveRepositoryImpl(createClient(engine))

        val np = repo.fetchNowPlaying("https://radio.example.com/").getOrThrow()
        assertEquals("Midnight City", np.title)
        assertEquals("M83", np.artist)
        assertEquals("https://radio.example.com/art/123.jpg", np.artworkUrl)
        assertEquals("HEBIGAT FM", np.stationBadge)

        val session = repo.fetchSession("https://radio.example.com").getOrThrow()
        assertEquals("DJ Nova", session.djName)
        assertEquals(1, session.entries.size)
        assertEquals("Spinning synthwave classics tonight!", session.entries.first().message)

        val reqResult = repo.submitDjRequest("https://radio.example.com", "Play upbeat 90s").getOrThrow()
        assertTrue(reqResult.accepted)
        assertEquals("Queued up some 90s house for you!", reqResult.statusMessage)
        assertEquals(2, reqResult.queuePosition)
    }

    @Test
    fun resolveStreamUrl_prefersFlacWhenAvailable_elseFallsBackToMp3() = runTest {
        val flacOkEngine = MockEngine { request ->
            if (request.method == HttpMethod.Head && request.url.encodedPath == "/stream.flac") {
                respond("", HttpStatusCode.OK)
            } else {
                respond("", HttpStatusCode.NotFound)
            }
        }
        val repoWithFlac = SubwaveRepositoryImpl(createClient(flacOkEngine))
        val flacStream = repoWithFlac.resolveStreamUrl(
            "https://radio.example.com",
            StreamQualityPreference.AUTO_FLAC_FALLBACK
        ).getOrThrow()
        assertEquals("https://radio.example.com/stream.flac", flacStream.streamUrl)
        assertEquals("audio/flac", flacStream.mimeType)

        val flacMissingEngine = MockEngine { respond("", HttpStatusCode.NotFound) }
        val repoFallback = SubwaveRepositoryImpl(createClient(flacMissingEngine))
        val mp3Stream = repoFallback.resolveStreamUrl(
            "https://radio.example.com",
            StreamQualityPreference.AUTO_FLAC_FALLBACK
        ).getOrThrow()
        assertEquals("https://radio.example.com/stream.mp3", mp3Stream.streamUrl)
        assertEquals("audio/mpeg", mp3Stream.mimeType)
    }
}
