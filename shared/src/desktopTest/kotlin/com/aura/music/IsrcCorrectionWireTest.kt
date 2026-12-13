package com.aura.music

import com.aura.music.data.network.*
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import kotlin.test.*

class IsrcCorrectionWireTest {
    @Test fun correctionOmitsNullMetadataEvenWithTheLegacyEncodeDefaultsConfiguration() = runBlocking {
        val received = LinkedBlockingQueue<JsonObject>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/me/sync/files/local-A/metadata") { request ->
            received.add(Json.parseToJsonElement(request.requestBody.bufferedReader().readText()).jsonObject)
            val response = """{"data":{"track_id":"local-A","isrc":"GBDUW0000059"}}""".toByteArray()
            request.responseHeaders.add("Content-Type", "application/json")
            request.sendResponseHeaders(200, response.size.toLong())
            request.responseBody.use { it.write(response) }
        }
        server.start()
        val client = HttpClient {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }) }
            install(HttpTimeout) { requestTimeoutMillis = 5000 }
        }
        try {
            val api = KtorAuraApiService(client, "http://127.0.0.1:${server.address.port}")
            api.updateSyncFileMetadata("Bearer synthetic", "local-A", SyncedFileMetadataUpdateRequest("local-A",
                isrc = "GBDUW0000059", replaceIsrc = true, expectedIsrc = "FR9W12600001", expectedUpdatedAt = "r1"))
            val correction = received.remove()
            assertEquals(setOf("track_id", "isrc", "replace_isrc", "expected_isrc", "expected_updated_at"), correction.keys)
            assertTrue(correction["replace_isrc"]!!.jsonPrimitive.boolean)
            api.updateSyncFileMetadata("Bearer synthetic", "local-A", SyncedFileMetadataUpdateRequest("local-A", title = "Edited"))
            val ordinary = received.remove()
            assertEquals(JsonNull, ordinary["album_title"]) // Existing explicit-null contract remains unchanged.
            assertEquals("Edited", ordinary["title"]!!.jsonPrimitive.content)
        } finally { client.close(); server.stop(0) }
    }
}
