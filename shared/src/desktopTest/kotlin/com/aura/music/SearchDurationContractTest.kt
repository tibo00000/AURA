package com.aura.music

import com.aura.music.data.network.*
import com.aura.music.data.local.MetadataReviewChoice
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import kotlin.test.*

class SearchDurationContractTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Test fun bangSearchKeepsAllResultsIncludingTheEleventhWithoutDuration() {
        val payload = javaClass.getResource("/search-missing-duration.json")!!.readText()
        val response = json.decodeFromString<AuraResponse<SearchResponseData>>(payload)
        val rows = response.data!!.tracks
        assertEquals(25, rows.size)
        assertNull(rows[10].durationMs)
        assertEquals("On t'has ficat aquesta nit?", rows[10].title)
        assertTrue(rows.any { it.title.contains("Bang", ignoreCase = true) })
        assertTrue(rows.any { (it.durationMs ?: 0) > 0 })
    }

    @Test fun omittedDurationIsUnknownAndExplicitZeroIsNotInventedAsAKnownDuration() {
        val base = """{"id":"track","title":"Bang","display_artist_name":"PNL","display_album_title":null,"cover_uri":null} """
        assertNull(json.decodeFromString<TrackSummary>(base).durationMs)
        val row = json.decodeFromString<TrackSummary>(base.trim().dropLast(1) + ",\"duration_ms\":0}")
        assertEquals(0, row.durationMs)
    }

    @Test fun choiceSnapshotAndConditionalCorrectionHaveGeneratedTypedSerializers() {
        val choice = MetadataReviewChoice("deezer:42", "Autre titre", "Artiste", isrc = "GBDUW0000059")
        assertEquals(choice, json.decodeFromString<MetadataReviewChoice>(json.encodeToString(choice)))
        val correction = SyncedFileMetadataUpdateRequest("local-A", isrc = "GBDUW0000059",
            replaceIsrc = true, expectedIsrc = "fr-9w1-26-00001", expectedUpdatedAt = "r1")
        val payload = json.parseToJsonElement(json.encodeToString(correction)).jsonObject
        assertTrue(payload["replace_isrc"]!!.jsonPrimitive.boolean)
        assertEquals("FR9W12600001", payload["expected_isrc"]!!.jsonPrimitive.content)
        assertEquals("r1", payload["expected_updated_at"]!!.jsonPrimitive.content)
    }
}
