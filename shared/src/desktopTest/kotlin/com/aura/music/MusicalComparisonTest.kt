package com.aura.music

import com.aura.music.domain.identity.*
import kotlinx.serialization.json.*
import kotlin.test.*

class MusicalComparisonTest {
    private val fixtures = Json.parseToJsonElement(javaClass.getResource("/isrc.json")!!.readText()).jsonObject
    private fun JsonObject.text(name: String) = (get(name) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.flag(name: String) = (get(name) as? JsonPrimitive)?.booleanOrNull ?: false

    @Test fun sharedPolicyFixtures() {
        fixtures.getValue("comparison_policy").jsonArray.forEach { raw ->
            val c = raw.jsonObject
            val decision = when (c.text("user_decision")) {
                "link" -> MusicalDecision.LINK
                "distinct" -> MusicalDecision.DISTINCT
                else -> MusicalDecision.NONE
            }
            val result = compareMusicalIdentity(c.text("left_isrc"), c.text("right_isrc"),
                c.flag("same_reference"), c.flag("legacy_match"), decision)
            assertEquals(c.text("expected"), result.name.lowercase(), c.text("name"))
        }
    }

    @Test fun automaticSelectionsKeepIdsAndDoNotBridgeUnknownCodes() {
        fixtures.getValue("automatic_representatives").jsonArray.forEach { raw ->
            val c = raw.jsonObject
            val tracks = c.getValue("tracks").jsonArray.map { it.jsonObject }
            val selected = distinctMusicalRepresentatives(tracks, { it.text("id")!! }, { it.text("isrc") })
            assertEquals(c.getValue("expected_ids").jsonArray.map { it.jsonPrimitive.content }, selected.map { it.text("id") }, c.text("name"))
            assertEquals(tracks, c.getValue("tracks").jsonArray.map { it.jsonObject })
        }
    }

    @Test fun codeIndexKeepsEveryEditionWithoutAUniqueKey() {
        val index = MusicalCodeIndex(listOf("album" to "GBDUW0000059", "compilation" to "gb-duw-00-00059", "live" to "FR9W12600001")) { it.second }
        assertEquals(listOf("album", "compilation"), index.candidates("GBDUW0000059").map { it.first })
        assertTrue(index.candidates(null).isEmpty())
    }

    @Test fun candidateIndexDoesNotBridgeUnknownMetadataOrOverwriteEditionsAtScale() {
        data class Candidate(val id: String, val code: String?, val key: String)
        val rows = (0 until 50000).map { Candidate("id-$it", "USAAA" + it.toString().padStart(7, '0'), "same-title") }
        val index = MusicalCandidateIndex(rows, { it.code }, { listOf(it.id) }, { it.key })
        rows.forEach { assertEquals(it, index.resolve(it.code).selected) }
        assertNull(index.resolve(null, key = "same-title").selected)
        assertEquals(MusicalComparison.CONFLICT, index.resolve("FR9W12600001", listOf("id-1")).comparison)
        assertEquals(50000, rows.size)
    }

    @Test fun artworkRequiresTheEditionAndContradictoryReferenceIsBlocked() {
        val a = com.aura.music.data.network.TrackSummary("a", "Song", "Artist", "Album", 180000, "https://example.invalid/a", isrc = "GBDUW0000059")
        val compilation = a.copy(id = "compilation", displayAlbumTitle = "Compilation")
        val live = a.copy(id = "live", isrc = "FR9W12600001")
        assertEquals(a, catalogueMetadataCandidate(listOf(compilation, live, a), "target", a.isrc, "Song", "Artist", "Album"))
        assertNull(catalogueMetadataCandidate(listOf(compilation), "target", a.isrc, "Song", "Artist", "Album"))
        assertNull(catalogueMetadataCandidate(listOf(live), "live", a.isrc, "Song", "Artist", "Album"))
        assertNull(catalogueMetadataCandidate(listOf(a, compilation), "target", a.isrc, "Song", "Artist", null))
    }
}
