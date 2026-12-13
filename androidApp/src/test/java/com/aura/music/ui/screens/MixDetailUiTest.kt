package com.aura.music.ui.screens

import android.app.Application
import androidx.compose.material3.MaterialTheme
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.io.File
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.aura.music.data.network.WeeklyMixData
import com.aura.music.data.network.WeeklyMixTrack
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
class MixDetailUiTest {
    @get:Rule val compose = createComposeRule()
    private val ready = WeeklyMixData(status = "ready", readyCount = 30,
        tracks = (1..30).map { WeeklyMixTrack("track-$it", "Titre $it", "Artiste · Invité") })

    @Test fun explorationKeepsExplanationsInPreparationAndCanUndoPositiveOpinionWithoutRemovingLibrary() {
        var value by mutableStateOf(ready.copy(kind = "artist_exploration",
            coverage = listOf(com.aura.music.data.network.ArtistCoverage("artist-1", "Mon artiste", 12, 140)),
            tracks = ready.tracks.map { it.copy(reason = "Dans la discographie de Mon artiste", layer = "A") }))
        val votes = mutableListOf<Int>()
        compose.setContent { AuraTheme {
            MixDetailContent(weeklyMixPage(value, true, null, exploration = true), false, {}, {}, {}, {}, {},
                { id -> value = value.copy(tracks = value.tracks.map { if(it.id == id) it.copy(libraryVisible = true, feedback = 1) else it }) },
                {}, { id, vote -> votes += vote; value = value.copy(tracks = value.tracks.map { if(it.id == id) it.copy(feedback = vote) else it }) })
        } }
        compose.onNodeWithText("Exploration artistes").assertExists()
        compose.onNodeWithText("Découverte de la semaine").assertDoesNotExist()
        compose.onNodeWithText("Mon artiste · 12 connus sur 140 recensés · catalogue partiel").assertDoesNotExist()
        compose.onAllNodesWithText("Dans la discographie de Mon artiste").assertCountEquals(0)
        compose.onNodeWithText("Le catalogue de tes artistes, leurs collaborations et au-delà").assertDoesNotExist()
        compose.onNodeWithText("Voir la préparation").assertExists()
        capture("artist-exploration")
        compose.onNodeWithContentDescription("Donner un avis sur Titre 1").performScrollTo().performClick()
        compose.onNodeWithContentDescription("J’aime, ajouter Titre 1 à la bibliothèque").performClick()
        compose.onNodeWithContentDescription("Modifier l’avis sur Titre 1 : ajouté à la bibliothèque").performClick()
        compose.onNodeWithContentDescription("Annuler l’avis positif").performClick()
        compose.runOnIdle { assertEquals(listOf(0), votes); assertTrue(value.tracks.first().libraryVisible == true) }
    }

    @Test fun explorationCardIsNamedIndependentlyAndCannotPlayBeforeThirtyTracks() {
        var plays = 0
        compose.setContent { AuraTheme {
            WeeklyMixContent(ready.copy(status = "preparing", readyCount = 12), true, null, false, false,
                {}, {}, {}, {}, { plays++ }, exploration = true)
        } }
        compose.onNodeWithText("Exploration artistes").assertExists()
        compose.onNodeWithText("12 / 30").assertExists()
        compose.onNodeWithContentDescription("Écouter le mix").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, plays) }
    }

    @Test fun readyExplorationHasItsOwnAccessibleNavigationLabel() {
        var opens = 0
        compose.setContent { AuraTheme {
            WeeklyMixContent(ready, true, null, false, false, { opens++ }, {}, {}, {}, {}, exploration = true)
        } }
        compose.onNodeWithContentDescription("Ouvrir Exploration artistes").performClick()
        compose.onNodeWithContentDescription("Ouvrir mon mix").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test fun procedureAndBackAreNavigationActionsInReadyAndPreparingStates() {
        var value by mutableStateOf(ready)
        var procedures = 0; var backs = 0; var mutations = 0
        compose.setContent { AuraTheme {
            MixDetailContent(weeklyMixPage(value, true, null), false, { backs++ }, { mutations++ },
                { mutations++ }, {}, { procedures++ }, { mutations++ }, { mutations++ }, { _, _ -> mutations++ })
        } }
        compose.onNodeWithText("Voir la préparation").performClick()
        capture("ready")
        compose.onNodeWithText("Découverte de la semaine").assertExists()
        compose.onNodeWithText("Graines Deezer retenues").assertDoesNotExist()
        compose.runOnIdle { value = ready.copy(status = "preparing", readyCount = 18) }
        compose.onNodeWithText("18 / 30").assertExists()
        compose.onNodeWithContentDescription("Écouter le mix").assertIsNotEnabled()
        compose.onNodeWithText("Avec mes favoris").assertIsNotEnabled()
        compose.onNodeWithText("Titre 1").assertDoesNotExist()
        capture("preparing")
        compose.onNodeWithText("Voir la préparation").performClick()
        compose.onNodeWithContentDescription("Retour à l’accueil").performClick()
        compose.runOnIdle { assertEquals(2, procedures); assertEquals(1, backs); assertEquals(0, mutations) }
    }

    @Test fun rowPlaybackAndLibraryAdditionUseExactIdsAndAreNeverAutomatic() {
        var value by mutableStateOf(ready)
        val plays = mutableListOf<String>(); val additions = mutableListOf<String>(); val modes = mutableListOf<Boolean>()
        compose.setContent { AuraTheme {
            MixDetailContent(weeklyMixPage(value, true, null), false, {}, { modes += it }, {}, {}, {},
                { id -> additions += id; value = value.copy(tracks = value.tracks.map { if(it.id == id) it.copy(libraryVisible = true) else it }) },
                { plays += it }, { _, _ -> })
        } }
        compose.runOnIdle { assertTrue(plays.isEmpty()); assertTrue(additions.isEmpty()); assertTrue(modes.isEmpty()) }
        compose.onNodeWithText("Titre 1").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Donner un avis sur Titre 1").performClick()
        compose.onNodeWithContentDescription("J’aime, ajouter Titre 1 à la bibliothèque").performClick()
        compose.onNodeWithContentDescription("Modifier l’avis sur Titre 1 : ajouté à la bibliothèque").assertExists()
        compose.onNodeWithContentDescription("Écouter le mix").performScrollTo().performClick()
        compose.onNodeWithText("Avec mes favoris").performClick()
        compose.runOnIdle { assertEquals(listOf("track-1"), plays); assertEquals(listOf("track-1"), additions); assertEquals(listOf(false, true), modes) }
    }

    @Test fun busyOrRejectedTrackCannotStartPlaybackAndRejectionCanBeUndone() {
        var value by mutableStateOf(ready.copy(tracks = ready.tracks.map { it.copy(feedback = -1) }))
        var busy by mutableStateOf(false)
        val votes = mutableListOf<Pair<String, Int>>()
        compose.setContent { AuraTheme {
            MixDetailContent(weeklyMixPage(value, true, null), busy, {}, { error("No playback") }, {}, {}, {}, {},
                { error("No rejected playback") }, { id, vote -> votes += id to vote; value = value.copy(tracks = value.tracks.map { if(it.id == id) it.copy(feedback = vote) else it }) })
        } }
        compose.onNodeWithText("Titre 1").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithContentDescription("Modifier l’avis sur Titre 1 : écarté des recommandations").performClick()
        compose.onNodeWithContentDescription("Autoriser à nouveau Titre 1 dans les recommandations").performClick()
        compose.runOnIdle { assertEquals(listOf("track-1" to 0), votes); busy = true }
        compose.onNodeWithContentDescription("Écouter le mix").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Avec mes favoris").assertIsNotEnabled()
    }

    @Test fun directThumbDownRecordsRejectionWithoutLibraryAdditionOrPlayback() {
        val votes = mutableListOf<Pair<String, Int>>()
        compose.setContent { AuraTheme {
            MixDetailContent(weeklyMixPage(ready, true, null), false, {}, { error("No play") }, {}, {}, {},
                { error("No addition") }, { error("No play") }, { id, vote -> votes += id to vote })
        } }
        compose.onNodeWithContentDescription("Donner un avis sur Titre 1").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Ne plus recommander Titre 1").performClick()
        compose.runOnIdle { assertEquals(listOf("track-1" to -1), votes) }
    }

    @Test fun loadingAndMalformedReadyAreNeverLabeledAsPreparationAndAccountChangeHidesTracks() {
        assertEquals(MixPageStatus.Loading, weeklyMixPage(null, true, null).status)
        assertEquals(MixPageStatus.Unavailable, weeklyMixPage(ready.copy(tracks = ready.tracks.take(29)), true, null).status)
        assertEquals(MixPageStatus.Unavailable, weeklyMixPage(ready.copy(tracks = List(30) { ready.tracks.first() }), true, null).status)
        assertTrue(weeklyMixPage(ready, false, null).tracks.isEmpty())
        assertFalse(weeklyMixPage(ready, false, null).canRenew)
        assertEquals(0, weeklyMixPage(ready.copy(status = "pending", readyCount = -1), true, null).readyCount)
    }

    @Test fun samePresentationSupportsAnotherMethodWithoutWeeklyCopy() {
        val model = weeklyMixPage(ready, true, null).copy(title = "Autour de mes favoris", description = "Autre méthode",
            information = "30 titres choisis pour toi")
        compose.setContent { AuraTheme { MixDetailContent(model, false, {}, {}, {}, {}, {}, {}, {}, { _, _ -> }) } }
        compose.onNodeWithText("Autour de mes favoris").assertExists()
        compose.onNodeWithText("Autre méthode").assertExists()
        compose.onNodeWithText("30 titres choisis pour toi").assertExists()
        compose.onNodeWithText("Découverte de la semaine").assertDoesNotExist()
    }

    @Test fun contextMenuOpensArtistOrAlbumUsingTheOriginalTrackId() {
        val opened = mutableListOf<String>()
        compose.setContent { AuraTheme {
            MixDetailContent(weeklyMixPage(ready, true, null), false, {}, {}, {}, {}, {}, {}, {}, { _, _ -> },
                onViewArtist = { opened += "artist:$it" }, onViewAlbum = { opened += "album:$it" })
        } }
        compose.onNodeWithContentDescription("Options pour Titre 1").performScrollTo().performClick()
        compose.onNodeWithText("Voir l’artiste").performClick()
        compose.onNodeWithContentDescription("Options pour Titre 1").performClick()
        compose.onNodeWithText("Voir l’album").performClick()
        compose.runOnIdle { assertEquals(listOf("artist:track-1", "album:track-1"), opened) }
    }

    private fun capture(name: String) {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir"))).absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() }
        val output = File(root, "scratch/mix-detail/$name.png").apply { parentFile!!.mkdirs() }
        compose.runOnIdle {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
            val view = activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
