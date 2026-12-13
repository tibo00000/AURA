package com.aura.music.ui.screens

import android.app.Application
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.local.ArtistBrowseRow
import com.aura.music.data.network.TrackSummary
import com.aura.music.data.network.ArtistSummary
import com.aura.music.data.repository.HybridSearchResult
import com.aura.music.ui.search.*
import com.aura.music.ui.theme.AuraTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UnifiedSearchUiTest {
    @get:Rule val compose = createComposeRule()
    private fun local(id: String, isrc: String? = null) = TrackListRow(id, null, null, "Même nom", "Artiste", null, "content://audio/$id", 1000, null, true, isrc = isrc)
    private fun online(id: String, isrc: String? = null) = TrackSummary(id, "Même nom", "Artiste", null, coverUri = null, isrc = isrc)
    private fun result() = HybridSearchResult("Damso", null, localTracks = listOf(local("a"), local("b")), onlineTracks = listOf(online("x"), online("y")))

    @Test fun exactOnlineTitlesPrecedePartialLibraryMatchesForTheRealQuery() {
        val source = result().copy(query = "tu me regardes",
            localTracks = listOf(local("angele").copy(title = "Tu me regardes"),
                local("tif").copy(title = "IL EST 2H ET TU ME MANQUES"),
                local("josman").copy(title = "Tulum, México")),
            onlineTracks = listOf(online("raoul").copy(title = "Tu me regardes"),
                online("sadaune").copy(title = "TU ME REGARDES")))
        assertEquals(listOf("library:angele", "online:raoul", "online:sadaune", "library:tif", "library:josman"),
            unifySearchResults(source).tracks.map { it.key })
    }

    @Test fun accentedExactNamesRankBeforePartialNamesWithoutMergingIdentities() {
        val source = result().copy(query = "angele", localTracks = emptyList(), onlineTracks = emptyList(),
            localArtists = listOf(ArtistBrowseRow("partial", "Angelo", null, 1, 1)),
            onlineArtists = listOf(ArtistSummary("exact", "Angèle", null), ArtistSummary("homonym", "Angèle", null)))
        assertEquals(listOf("exact", "homonym", "partial"), unifySearchResults(source).artists.map { it.id })
    }

    @Test fun combinedTitleAndArtistTokensRankBeforeUnrelatedPartialTitle() {
        val source = result().copy(query = "angele tu me regardes", onlineTracks = emptyList(),
            localTracks = listOf(local("partial").copy(title = "Tu me manques", artistName = "Autre artiste"),
                local("expected").copy(title = "Tu me regardes", artistName = "Angèle")))
        assertEquals("library:expected", unifySearchResults(source).tracks.first().key)
    }

    @Test fun sourcesAreInterleavedAndNamesNeverSuppressRecordingsOrArtists() {
        val source = result().copy(localArtists = listOf(ArtistBrowseRow("local-artist", "Homonyme", null, 1, 1)), onlineArtists = listOf(ArtistSummary("online-artist", "Homonyme")))
        val merged = unifySearchResults(source)
        assertEquals(listOf("library:a", "online:x", "library:b", "online:y"), merged.tracks.map { it.key })
        assertEquals(listOf("local-artist", "online-artist"), merged.artists.map { it.id })
    }

    @Test fun reliableIdentityKeepsOriginalLibraryObjectAndConflictsRemainSeparate() {
        val track = local("owned", "GBDUW0000059")
        val merged = unifySearchResults(result().copy(localTracks = listOf(track), onlineTracks = listOf(online("other-id", "gb-duw-00-00059"), online("owned", "FRABC2600001"), online("owned", "FRABC2600001"))))
        assertEquals(2, merged.tracks.size)
        assertSame(track, (merged.tracks.first() as SearchTrackEntry.Library).track)
        assertEquals("FRABC2600001", (merged.tracks.last() as SearchTrackEntry.Online).track.isrc)
        val exact = unifySearchResults(result().copy(localTracks = listOf(track), onlineTracks = listOf(online("owned"))))
        assertEquals(1, exact.tracks.size)
    }

    @Test fun ambiguousOrMalformedIsrcDoesNotHideAnOnlineResult() {
        for (code in listOf("GBDUW0000059", "invalid")) {
            val merged = unifySearchResults(result().copy(localTracks = listOf(local("a", code), local("b", code)), onlineTracks = listOf(online("x", code))))
            assertEquals(3, merged.tracks.size)
        }
    }

    @Test fun mixedRowsHaveNoTabsAndKeepTheirOwnActionsAndNavigationIds() {
        val actions = mutableListOf<String>()
        val source = result().copy(localArtists = listOf(ArtistBrowseRow("artist-id", "Damso", null, 1, 1)))
        compose.setContent { AuraTheme { LazyColumn {
            unifiedSearchContent(unifySearchResults(source), false, {}, true,
                { actions += it }, {},
                { track -> Button(onClick = { actions += "local:${track.id}" }) { Text("Local ${track.id}") } },
                { track -> Button(onClick = { actions += "online:${track.id}" }) { Text("Cloud ${track.id}") } })
        } } }
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.SelectableGroup)).assertCountEquals(0)
        compose.onNodeWithText("Bibliothèque", substring = false).assertDoesNotExist()
        compose.onNodeWithText("En ligne", substring = false).assertDoesNotExist()
        compose.onNodeWithText("Damso").performClick()
        compose.onNodeWithText("Local a").performClick()
        compose.onNodeWithText("Cloud x").performClick()
        compose.runOnIdle { assertEquals(listOf("artist-id", "local:a", "online:x"), actions) }
    }

    @Test fun offlineLibraryResultsStayVisibleAndEmptyStateIsShared() {
        var source by mutableStateOf(result().copy(onlineTracks = emptyList()))
        compose.setContent { AuraTheme { LazyColumn {
            unifiedSearchContent(unifySearchResults(source), true, {}, false, {}, {},
                { Text("Local ${it.id}") }, { Text("Online ${it.id}") })
        } } }
        compose.onNodeWithText("Local a").assertExists()
        compose.onNodeWithText("Aucun résultat").assertDoesNotExist()
        compose.runOnIdle { source = source.copy(localTracks = emptyList(), onlineTracks = listOf(online("x"))) }
        compose.onNodeWithText("Online x").assertExists()
        compose.runOnIdle { source = source.copy(onlineTracks = emptyList()) }
        compose.onNodeWithText("Aucun résultat").assertExists()
    }

    @Test fun editingACompletedQueryRestoresPageSuggestions() {
        val completed = SearchUiState(query = "Damso", currentFullSearchResult = result(), showLocalSuggestionsDropdown = true)
        assertTrue(completed.isSearchComplete)
        val edited = completed.copy(query = "Dinos")
        assertFalse(edited.isSearchComplete)
        assertTrue(edited.shouldShowSuggestions)
    }

    @Test fun suggestionsStayBelowTheFieldAndSelectTheExactLocalArtist() {
        var selected: String? = null
        val source = result().copy(localArtists = listOf(ArtistBrowseRow("artist-id", "Damso", null, 1, 1)))
        compose.setContent { AuraTheme { androidx.compose.foundation.layout.Column {
            SearchBarInput("Dams", {}, {}, {})
            LocalSuggestionsSection(source, {}, { selected = it.id }, {})
        } } }
        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        val suggestion = compose.onNodeWithText("Damso").fetchSemanticsNode().boundsInRoot
        assertTrue(suggestion.top >= field.bottom)
        compose.onNodeWithText("Damso").performClick()
        compose.runOnIdle { assertEquals("artist-id", selected) }
    }
}
