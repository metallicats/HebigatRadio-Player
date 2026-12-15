package com.hebigat.radio.data.remote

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

class JellyfinClientTest {

    private fun createClient(engine: MockEngine): HttpClient = HttpClient(engine) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; isLenient = true })
        }
    }

    @Test
    fun authenticateAndFetchTracks_parsesAudioItems() = runTest {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/Users/AuthenticateByName" -> {
                    assertEquals(HttpMethod.Post, request.method)
                    respond(
                        content = """{"AccessToken":"tok-abc","User":{"Id":"usr-42"}}""",
                        status = HttpStatusCode.OK,
                        headers = jsonHeaders
                    )
                }
                "/Users/usr-42/Items" -> respond(
                    content = """
                        {
                          "Items": [
                            {
                              "Id": "item-77",
                              "Name": "Nude",
                              "Album": "In Rainbows",
                              "Artists": ["Radiohead"],
                              "RunTimeTicks": 2550000000,
                              "MediaSources": [
                                {
                                  "Container": "flac",
                                  "MediaStreams": [
                                    {"Type": "Audio", "Codec": "flac", "SampleRate": 96000, "BitDepth": 24}
                                  ]
                                }
                              ]
                            }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders
                )
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val client = JellyfinClient(createClient(engine))
        val auth = client.authenticate("https://jf.example.com", "bob", "pw").getOrThrow()
        assertEquals("tok-abc", auth.accessToken)
        assertEquals("usr-42", auth.userId)

        val tracks = client.fetchTracks("srv2", "https://jf.example.com", auth.userId, auth.accessToken).getOrThrow()
        assertEquals(1, tracks.size)
        val first = tracks.first()
        assertEquals("Nude", first.title)
        assertEquals("Radiohead", first.artist)
        assertEquals(255_000L, first.durationMs)
        assertEquals(96_000, first.sampleRate)
        assertEquals(24, first.bitDepth)
        assertTrue(first.streamUrl?.contains("/Items/item-77/Download?api_key=tok-abc") == true)
    }
}
