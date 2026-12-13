package com.aura.music.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.*
import io.ktor.http.content.TextContent
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ArtistExplorationApiTest {
    @Test fun recentCloudAndMixVerificationDecodeWithoutInventingMetadata() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            assertEquals("Bearer synthetic", request.headers[HttpHeaders.Authorization])
            val data = if (request.url.encodedPath == "/me/catalogue/audio/recent")
                """{"items":[{"id":"track:one","cloud_acquired_at":"2026-12-13T10:00:00Z","isrc":null}]}"""
                else """{"status":"ready","week":"2026-12-07","generation_id":"one","verified_at":"2026-12-13T10:00:00Z","valid_until":"2026-12-14T06:00:00+01:00"}"""
            respond("""{"data":$data}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
        try {
            val api = KtorAuraApiService(client, "https://synthetic.invalid")
            val recent = api.recentCloudAudio("Bearer synthetic").data!!.items.single()
            assertNull(recent.title); assertNull(recent.isrc); assertEquals("2026-12-13T10:00:00Z", recent.acquiredAt)
            val mix = api.weeklyMix("Bearer synthetic").data!!
            assertEquals("one", mix.generationId); assertEquals("2026-12-14T06:00:00+01:00", mix.validUntil)
        } finally { client.close() }
    }
    @Test fun endpointsAndBearerStaySeparateAndWeightedProfileIsTransmitted() = runBlocking {
        val paths = mutableListOf<String>()
        var postedWeight: Double? = null
        val client = HttpClient(MockEngine { request ->
            paths += request.url.encodedPath
            assertEquals("Bearer synthetic", request.headers[HttpHeaders.Authorization])
            if (request.url.encodedPath.endsWith("/refresh")) {
                postedWeight = Json.parseToJsonElement((request.body as TextContent).text)
                    .jsonObject.getValue("artists").jsonArray.first().jsonObject.getValue("weight").jsonPrimitive.double
            }
            respond("""{"data":{"status":"pending","kind":"artist_exploration","coverage":[{"id":"art_1","name":"Artist","known":12,"total":140}],"eligible":true,"value":0}}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
        try {
            val api = KtorAuraApiService(client, "https://synthetic.invalid")
            api.weeklyMix("Bearer synthetic")
            val value = api.explorationMix("Bearer synthetic").data!!
            assertEquals(140, value.coverage.first().total)
            api.registerExplorationMix("Bearer synthetic", WeeklyProfile(listOf(WeeklySeed("Artist", "27", 42.0)), emptyList(), emptyList()), true)
            api.explorationProcedure("Bearer synthetic")
            api.setExplorationFeedback("Bearer synthetic", WeeklyFeedbackRequest("track", 0))
            assertEquals(listOf("/me/weekly-mix", "/me/artist-exploration", "/me/artist-exploration/refresh",
                "/me/artist-exploration/procedure", "/me/artist-exploration/feedback"), paths)
            assertEquals(42.0, postedWeight)
        } finally { client.close() }
    }
}
