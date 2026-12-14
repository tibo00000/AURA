package com.aura.music.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aura.music.domain.player.QueuedTrack
import com.aura.music.domain.player.TrackSource
import com.aura.music.ui.theme.AuraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerScreenUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun discoveryIndicatorAppearsLeftOfTitleWithoutChangingPlayerVerticalHeight() {
        var current by mutableStateOf(
            QueuedTrack(
                trackId = "trk_std",
                title = "Titre standard",
                artistName = "Artiste Test",
                albumTitle = "Album Test",
                isDiscovery = false,
            )
        )
        var anchorBounds by mutableStateOf<Rect?>(null)
        var artistBounds by mutableStateOf<Rect?>(null)
        var titleBounds by mutableStateOf<Rect?>(null)
        var starBounds by mutableStateOf<Rect?>(null)

        compose.setContent {
            AuraTheme {
                Column {
                    PlayerTrackMetaBlock(
                        track = current,
                        onArtistClick = {},
                        onAlbumClick = {},
                    )
                    Text(
                        text = "controls-anchor",
                        modifier = Modifier.onGloballyPositioned { anchorBounds = it.boundsInRoot() },
                    )
                }
            }
        }
        compose.waitForIdle()
        val baselineAnchorTop = requireNotNull(anchorBounds).top
        val baselineArtistTop = compose.onNodeWithText("Artiste Test").fetchSemanticsNode().boundsInRoot.top

        compose.runOnIdle {
            current = current.copy(
                trackId = "trk_mix",
                title = "Titre découverte",
                isDiscovery = true,
            )
        }
        compose.waitForIdle()

        val mixAnchorTop = requireNotNull(anchorBounds).top
        artistBounds = compose.onNodeWithText("Artiste Test").fetchSemanticsNode().boundsInRoot
        titleBounds = compose.onNodeWithText("Titre découverte").fetchSemanticsNode().boundsInRoot
        starBounds = compose.onNodeWithContentDescription("Découverte AURA").fetchSemanticsNode().boundsInRoot

        assertEquals(baselineAnchorTop, mixAnchorTop, 0.5f)
        assertEquals(baselineArtistTop, requireNotNull(artistBounds).top, 0.5f)
        assertTrue(
            "L'étoile doit être à gauche du titre (${starBounds} vs ${titleBounds})",
            requireNotNull(starBounds).right <= requireNotNull(titleBounds).left + 1f,
        )

        // Switching to a track without album title also preserves vertical stability
        compose.runOnIdle {
            current = current.copy(albumTitle = null)
        }
        compose.waitForIdle()
        assertEquals(baselineAnchorTop, requireNotNull(anchorBounds).top, 0.5f)
    }

    @Test
    fun queueCardsAndRowsPlaceStarLeftOfTitleAndTriggerPlayOnTap() {
        val nowTrack = QueuedTrack(
            trackId = "trk_now",
            title = "En cours Mix",
            artistName = "Artiste Now",
            isDiscovery = true,
        )
        val priorityTrack = QueuedTrack(
            trackId = "trk_pq",
            title = "Prio Mix",
            artistName = "Artiste PQ",
            source = TrackSource.PRIORITY,
            isDiscovery = true,
        )
        val mainTrack = QueuedTrack(
            trackId = "trk_mq",
            title = "Suite Mix",
            artistName = "Artiste MQ",
            source = TrackSource.CONTEXT,
            isDiscovery = true,
        )
        val clicks = mutableListOf<String>()
        val removals = mutableListOf<String>()

        compose.setContent {
            AuraTheme {
                Column {
                    NowPlayingQueueCard(
                        track = nowTrack,
                        isPlaying = false,
                        onArtistClick = {},
                        onTogglePlayPause = {},
                    )
                    PriorityQueueItemRow(
                        queuedTrack = priorityTrack,
                        isDragging = false,
                        onClick = { clicks.add("pq") },
                        onRemove = { removals.add("pq") },
                        dragModifier = Modifier,
                    )
                    MainQueueItemRow(
                        queuedTrack = mainTrack,
                        isDragging = false,
                        onClick = { clicks.add("mq") },
                        onRemove = { removals.add("mq") },
                        dragModifier = Modifier,
                    )
                }
            }
        }
        compose.waitForIdle()

        val starNodes = compose.onAllNodesWithContentDescription("Découverte AURA", useUnmergedTree = true)
            .fetchSemanticsNodes()
            .sortedBy { it.boundsInRoot.top }
        assertEquals(3, starNodes.size)
        val titleNodes = listOf(
            compose.onNodeWithText("En cours Mix", useUnmergedTree = true).fetchSemanticsNode(),
            compose.onNodeWithText("Prio Mix", useUnmergedTree = true).fetchSemanticsNode(),
            compose.onNodeWithText("Suite Mix", useUnmergedTree = true).fetchSemanticsNode(),
        )
        starNodes.zip(titleNodes).forEach { (star, title) ->
            assertTrue(
                "L'étoile doit précéder le titre à gauche",
                star.boundsInRoot.right <= title.boundsInRoot.left + 1f,
            )
        }

        compose.onNodeWithText("Prio Mix").performClick()
        compose.onNodeWithText("Suite Mix").performClick()
        compose.onNodeWithContentDescription("Retirer").performClick()
        compose.onNodeWithContentDescription("Retirer de la suite").performClick()

        compose.runOnIdle {
            assertEquals(listOf("pq", "mq"), clicks)
            assertEquals(listOf("pq", "mq"), removals)
        }
    }
}
