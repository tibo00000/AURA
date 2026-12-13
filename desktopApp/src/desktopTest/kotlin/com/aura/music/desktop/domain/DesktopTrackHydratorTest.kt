package com.aura.music.desktop.domain

import com.aura.music.desktop.utils.DesktopTrackMatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class DesktopTrackHydratorTest {

    @Test
    fun testExtractDeezerIdFromTrkToken() {
        // Encodage base64 url-safe de v1:track:deezer:3135556 -> djE6dHJhY2s6ZGVlemVyOjMxMzU1NTY
        val trackId = "trk_djE6dHJhY2s6ZGVlemVyOjMxMzU1NTY"
        val deezerId = DesktopTrackMatcher.extractDeezerId(trackId)
        assertNotNull(deezerId)
        assertEquals("3135556", deezerId)
    }

    @Test
    fun testExtractDeezerIdDirect() {
        val trackId = "deezer:12345678"
        val deezerId = DesktopTrackMatcher.extractDeezerId(trackId)
        assertEquals("12345678", deezerId)
    }

    @Test
    fun testExtractDeezerIdNumeric() {
        val trackId = "98765432"
        val deezerId = DesktopTrackMatcher.extractDeezerId(trackId)
        assertEquals("98765432", deezerId)
    }

    @Test fun matchingUsesCodesAndKeepsEveryEditionWithoutLastWins() {
        val original = com.aura.music.data.local.TrackListRow("original", null, null, "Song", "Artist", "Album", null, 180000, null, false, isrc = "GBDUW0000059")
        val edition = original.copy(id = "compilation", albumTitle = "Compilation")
        val index = DesktopTrackMatcher.index(listOf(original, edition))
        val online = com.aura.music.data.network.TrackSummary("target", "Other labels", "Other Artist", "Album", 180000, null, isrc = original.isrc)
        kotlin.test.assertEquals(listOf(original, edition), DesktopTrackMatcher.resolve(index, online).candidates)
        kotlin.test.assertNull(DesktopTrackMatcher.resolve(index, online.copy(isrc = "FR9W12600001", title = "Song", displayArtistName = "Artist")).selected)
        val unknown = online.copy(isrc = null, title = "Song", displayArtistName = "Artist")
        kotlin.test.assertNull(DesktopTrackMatcher.resolve(DesktopTrackMatcher.index(listOf(original, edition.copy(isrc = "FR9W12600001"))), unknown).selected)
    }

    @Test fun hydrationRejectsContradictoryOrAmbiguousEditions() {
        val target = com.aura.music.data.local.TrackListRow("original", null, null, "Song", "Artist", "Album", null, 180000, null, false, isrc = "GBDUW0000059")
        val json = kotlinx.serialization.json.Json
        fun candidate(id: Int, code: String, album: String) = json.parseToJsonElement("""{"id":$id,"title":"Song","isrc":"$code","artist":{"name":"Artist"},"album":{"title":"$album"}}""").let { it as kotlinx.serialization.json.JsonObject }
        val a = candidate(1, target.isrc!!, "Album")
        val b = candidate(2, "FR9W12600001", "Album")
        val compilation = candidate(3, target.isrc!!, "Compilation")
        kotlin.test.assertEquals(a, DesktopTrackHydrator.selectHydrationCandidate(target, listOf(b, compilation, a), null))
        kotlin.test.assertNull(DesktopTrackHydrator.selectHydrationCandidate(target, listOf(b), "2"))
        kotlin.test.assertNull(DesktopTrackHydrator.selectHydrationCandidate(target.copy(albumTitle = null), listOf(a, compilation), null))
    }
}
