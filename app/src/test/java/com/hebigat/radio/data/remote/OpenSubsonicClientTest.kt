package com.hebigat.radio.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenSubsonicClientTest {

    private fun createClient(engine: MockEngine): HttpClient = HttpClient(engine) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; isLenient = true })
        }
    }

    @Test
    fun md5Hex_computesExpectedHash() {
        assertEquals("e99a18c428cb38d5f260853678922e03", OpenSubsonicClient.md5Hex("abc123"))
    }

    @Test
    fun pingAndFetchTracks_parsesSongsWithRawStreamUrl() = runTest {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/rest/ping.view" -> respond(
                    content = """{"subsonic-response":{"status":"ok","version":"1.16.1"}}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders
                )
                "/rest/search3.view" -> respond(
                    content = """
                        {
                          "subsonic-response": {
                            "status": "ok",
                            "searchResult3": {
                              "song": [
                                {
                                  "id": "s-100",
                                  "title": "Teardrop",
                                  "artist": "Massive Attack",
                                  "album": "Mezzanine",
                                  "duration": 330,
                                  "coverArt": "al-10",
                                  "contentType": "audio/flac",
                                  "suffix": "flac",
                                  "samplingRate": 44100,
                                  "bitDepth": 16
                                }
                              ]
                            }
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders
                )
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val client = OpenSubsonicClient(createClient(engine))
        assertTrue(client.ping("https://navi.example.com", "alice", "secret").isSuccess)

        val tracks = client.fetchTracks("srv1", "https://navi.example.com", "alice", "secret").getOrThrow()
        assertEquals(1, tracks.size)
        val first = tracks.first()
        assertEquals("Teardrop", first.title)
        assertEquals("Massive Attack", first.artist)
        assertEquals(330_000L, first.durationMs)
        assertTrue(first.streamUrl?.contains("/rest/stream.view?id=s-100&format=raw") == true)
        assertTrue(first.artworkUri?.contains("/rest/getCoverArt.view?id=al-10") == true)
    }
}
