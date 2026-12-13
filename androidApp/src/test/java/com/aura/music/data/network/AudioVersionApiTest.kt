package com.aura.music.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class AudioVersionApiTest {
    private fun client(status: HttpStatusCode, body: String, onRequest: () -> Unit = {}) = HttpClient(MockEngine {
        onRequest()
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
    }) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }

    @Test fun rejectedChoiceDisplaysFastApiReasonAndNeverReplaysThePost() = runBlocking {
        var calls = 0
        val client = client(HttpStatusCode.BadRequest, """{"detail":"Invalid track ID format"}""") { calls++ }
        try {
            val response = KtorAuraApiService(client, "https://api.example.invalid").reassignAudio(
                "Bearer fixture", ReassignAudioRequestDto("track_legacy", "chosen-video"))
            assertNull(response.data)
            assertEquals("Invalid track ID format", response.error?.message)
            assertEquals("http_400", response.error?.code)
            assertEquals(1, calls)
        } finally { client.close() }
    }

    @Test fun preservesCanonicalErrorsAndHasAnHttpFallbackForProxyOrValidationErrors() = runBlocking {
        val payloads = listOf(
            """{"error":{"code":"conflict","message":"Previous download has not finished"}}""" to "Previous download has not finished",
            """{"detail":[{"type":"missing","input":"private request"}]}""" to "HTTP 409",
            "<html>proxy failure</html>" to "HTTP 409",
        )
        for ((payload, expected) in payloads) {
            val client = client(HttpStatusCode.Conflict, payload)
            try {
                val response = KtorAuraApiService(client, "https://api.example.invalid").reassignAudio(
                    "Bearer fixture", ReassignAudioRequestDto("trk_fixture", "chosen-video"))
                assertTrue(response.error!!.message.contains(expected))
                assertFalse(response.error!!.message.contains("private request"))
            } finally { client.close() }
        }
    }

    @Test fun candidateRefusalIsAnErrorAndSuccessfulEmptySearchRemainsEmpty() = runBlocking {
        for ((status, body) in listOf(
            HttpStatusCode.TooManyRequests to """{"detail":"Rate limit exceeded"}""",
            HttpStatusCode.OK to """{"data":{"items":[]}}""",
        )) {
            val client = client(status, body)
            try {
                val response = KtorAuraApiService(client, "https://api.example.invalid")
                    .searchCandidates("Bearer fixture", null, null, "artist song", 10)
                if (status == HttpStatusCode.OK) {
                    assertEquals(emptyList<YtmCandidateDto>(), response.data?.items)
                    assertNull(response.error)
                } else {
                    assertNull(response.data)
                    assertEquals("Rate limit exceeded", response.error?.message)
                }
            } finally { client.close() }
        }
    }

    @Test fun acceptedChoiceKeepsLegacyIdentityAndChosenVideoInTheRequest() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/downloads/reassign", request.url.encodedPath)
            assertEquals("Bearer fixture", request.headers[HttpHeaders.Authorization])
            val body = (request.body as io.ktor.http.content.TextContent).text
            assertTrue(body.contains("\"track_id\":\"track_legacy\""))
            assertTrue(body.contains("\"video_id\":\"chosen-video\""))
            respond("""{"data":{"job_id":"job_fixture","track_id":"track_legacy","status":"queued"}}""",
                HttpStatusCode.Created, headersOf(HttpHeaders.ContentType, "application/json"))
        }) { install(ContentNegotiation) { json() } }
        try {
            val response = KtorAuraApiService(client, "https://api.example.invalid").reassignAudio(
                "Bearer fixture", ReassignAudioRequestDto("track_legacy", "chosen-video"))
            assertEquals("job_fixture", response.data?.jobId)
            assertEquals("track_legacy", response.data?.trackId)
        } finally { client.close() }
    }
}
