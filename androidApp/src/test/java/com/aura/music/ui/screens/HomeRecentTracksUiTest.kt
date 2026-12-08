package com.aura.music.ui.screens

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.aura.music.data.local.TrackListRow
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
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeRecentTracksUiTest {
    @get:Rule val compose = createComposeRule()
    @Test fun favoriteAndPlaylistActionsRetainExactTrackWithoutStartingPlayback() {
        val track = TrackListRow("stable-id", "artist-id", "album-id", "Titre récent", "Artiste", "Album",
            null, 180000, null, false, isrc = "FRABC2400001")
        var liked: TrackListRow? = null
        var playlist: TrackListRow? = null
        var queued: TrackListRow? = null
        var plays = 0
        compose.setContent { AuraTheme {
            RecentTracksSection(listOf(track), { _, _, _ -> plays++ }, { liked = it }, { queued = it },
                { playlist = it }, {}, {})
        } }
        compose.onNodeWithContentDescription("Ajouter aux favoris").performClick()
        compose.onNodeWithContentDescription("Menu contextuel").performClick()
        compose.onNodeWithText("Ajouter à une playlist").performClick()
        compose.runOnIdle { assertSame(track, liked); assertSame(track, playlist); assertEquals(0, plays) }
        compose.onNodeWithContentDescription("Menu contextuel").performClick()
        compose.onNodeWithText("Ajouter à la file d'attente").performClick()
        compose.runOnIdle { assertSame(track, queued); assertEquals("FRABC2400001", queued?.isrc); assertEquals(0, plays) }
        compose.onNodeWithText("Titre récent").performClick()
        compose.runOnIdle { assertEquals(1, plays) }
    }
}
