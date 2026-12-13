package com.aura.music.ui.screens

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import com.aura.music.ui.theme.DeepBlack
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.aura.music.data.network.*
import com.aura.music.ui.theme.AuraTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeeklyMixUiTest {
    @get:Rule val compose = createComposeRule()
    private val ready = WeeklyMixData(status = "ready", readyCount = 30,
        tracks = (1..30).map { WeeklyMixTrack("track-$it", "Découverte $it", "Artiste · Invité") })

    @Test fun cachedMixKeepsItsCardWhileVerificationDisablesPlaybackWithoutDeadline() {
        var plays = 0
        var confirmed by mutableStateOf(false)
        compose.setContent { AuraTheme { Box(Modifier.fillMaxSize().background(DeepBlack)) {
            WeeklyMixContent(ready, true, null, false, false, {}, {}, {}, {}, { plays++ },
                playEnabled = confirmed, availability = if (confirmed) null else "Vérification en cours…")
        } } }
        compose.onNodeWithContentDescription("Chargement du mix").assertDoesNotExist()
        compose.onNodeWithText("Vérification en cours…").assertExists()
        compose.onNodeWithContentDescription("Écouter le mix").assertIsNotEnabled()
        compose.mainClock.advanceTimeBy(15_000)
        compose.onNodeWithText("Vérification en cours…").assertExists()
        compose.onNodeWithText("Réessayer").assertDoesNotExist()
        capture("verifying")
        compose.runOnIdle { confirmed = true }
        compose.onNodeWithContentDescription("Écouter le mix").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, plays) }
    }

    @Test fun procedureShowsRealStagesExpandsRadiosAndRefreshesWithoutPlayback() {
        var refreshes = 0
        val procedure = WeeklyProcedureData(true, "2026-11-30", "ready", events = listOf(
            WeeklyProcedureEvent("seeds", "Graines Deezer retenues", listOf(WeeklyProcedureItem("1", "Damso"))),
            WeeklyProcedureEvent("radio", "Radio artiste Damso", listOf(WeeklyProcedureItem("10", "Titre de la radio", "Invité"), WeeklyProcedureItem("11", "Autre titre")))
        ), selected = listOf(WeeklyProcedureItem("track-1", "Titre retenu", "Damso", available = true)))
        compose.setContent { AuraTheme { WeeklyProcedureContent(procedure, false, null, { refreshes++ }, {}) } }
        compose.onNodeWithText("Damso").assertExists()
        compose.onNodeWithText("Titre de la radio").assertDoesNotExist()
        compose.onNodeWithText("Radio artiste Damso (2) +").performClick()
        compose.onNodeWithText("Titre de la radio").assertExists()
        compose.onNodeWithText("Titre retenu").performScrollTo().assertExists()
        capture("procedure")
        compose.onNodeWithText("Actualiser").performClick()
        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test fun discoverySparklesHaveAnAccessibleLabel() {
        compose.setContent { AuraTheme { DiscoveryIndicator() } }
        compose.onNodeWithContentDescription("Découverte AURA").assertExists()
        capture("sparkles")
    }

    @Test fun thumbsConfirmLibraryAdditionOrRejectionAndAllowUndoOfRejection() {
        var value by mutableIntStateOf(0)
        val votes = mutableListOf<Int>()
        compose.setContent { AuraTheme {
            androidx.compose.foundation.layout.Row {
                DiscoveryThumb(false, value, false) { votes.add(it); value = it }
                DiscoveryThumb(true, value, false) { votes.add(it); value = it }
            }
        } }
        compose.onNodeWithContentDescription("Ne plus recommander ce titre").performClick()
        compose.onNodeWithContentDescription("Autoriser à nouveau dans les recommandations").performClick()
        compose.onNodeWithContentDescription("J’aime, ajouter à la bibliothèque").performClick()
        compose.onNodeWithContentDescription("Ajouté à la bibliothèque").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(listOf(-1, 0, 1), votes) }
    }

    @Test fun libraryAdditionIsExplicitAndIndependentFromPlayback() {
        var value by mutableStateOf(ready)
        var additions = 0
        var playback = 0
        compose.setContent { AuraTheme {
            WeeklyMixContent(value, true, null, false, true, {}, {}, {}, {}, { playback++ },
                onAddToLibrary = { id ->
                    additions++
                    value = value.copy(tracks = value.tracks.map { if (it.id == id) it.copy(libraryVisible = true) else it })
                })
            SideEffect { ShadowDialog.getLatestDialog()?.window?.setLayout(822, 1_782) }
        } }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertEquals(0, additions); assertEquals(0, playback) }
        compose.onNodeWithContentDescription("Donner un avis sur Découverte 1").performScrollTo().performClick()
        compose.onNodeWithContentDescription("J’aime, ajouter Découverte 1 à la bibliothèque").performClick()
        compose.onNodeWithContentDescription("Modifier l’avis sur Découverte 1 : ajouté à la bibliothèque").assertExists()
        compose.runOnIdle { assertEquals(1, additions); assertEquals(0, playback) }
    }

    private fun capture(name: String) {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir"))).absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() }
        val output = File(root, "scratch/weekly-mix/$name.png").apply { parentFile!!.mkdirs() }
        compose.runOnIdle {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
            val view = (ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window ?: activity.window).decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun incompleteOrDuplicateMixCannotExposePlayback() {
        var value by mutableStateOf(ready.copy(status = "preparing", readyCount = 29))
        var opened = false
        compose.setContent { AuraTheme { Box(Modifier.fillMaxSize().background(DeepBlack)) {
            WeeklyMixContent(value, true, null, false, false, { opened = true }, {}, {}, {}, {})
        } } }
        compose.onNodeWithText("29 / 30").assertExists()
        compose.onNodeWithContentDescription("Écouter le mix").assertDoesNotExist()
        compose.onNodeWithText("Mélanger avec mes favoris").assertDoesNotExist()
        capture("preparing")
        compose.runOnIdle { value = ready.copy(tracks = ready.tracks.take(29)) }
        compose.onNodeWithContentDescription("Écouter le mix").assertDoesNotExist()
        compose.runOnIdle { value = ready.copy(tracks = List(30) { ready.tracks.first() }) }
        compose.onNodeWithContentDescription("Écouter le mix").assertDoesNotExist()
        assertFalse(opened)
    }

    @Test fun readyMixOpensAndOffersBothPlaybackModesAndManualRenewal() {
        var opened by mutableStateOf(false)
        val playback = mutableListOf<Boolean>()
        var renewals = 0
        compose.setContent { AuraTheme { Box(Modifier.fillMaxSize().background(DeepBlack)) {
            WeeklyMixContent(ready, true, null, false, opened, { opened = true }, { opened = false },
                { renewals++ }, {}, { playback.add(it) })
            SideEffect { ShadowDialog.getLatestDialog()?.window?.setLayout(822, 1_782) }
        } } }
        compose.onNodeWithContentDescription("Ouvrir mon mix").assertExists()
        capture("ready")
        compose.onNodeWithContentDescription("Options du mix").performClick()
        compose.onNodeWithText("Renouveler le mix").performClick()
        compose.runOnIdle { assertEquals(1, renewals); assertTrue(playback.isEmpty()) }
        compose.onNodeWithContentDescription("Ouvrir mon mix").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithContentDescription("Écouter le mix").performClick()
        compose.onNodeWithText("Avec mes favoris").performClick()
        capture("list")
        compose.runOnIdle { assertEquals(listOf(false, true), playback) }
    }

    @Test fun preparationDetailsOpenProcedureWithoutOpeningMixOrPlayingOrRenewing() {
        var procedure = 0
        var otherActions = 0
        compose.setContent { AuraTheme {
            WeeklyMixContent(ready.copy(status = "preparing", readyCount = 18), true, null, false, false,
                { otherActions++ }, {}, { otherActions++ }, { otherActions++ }, { otherActions++ },
                onProcedure = { procedure++ })
        } }
        compose.onNodeWithText("18 / 30").assertExists()
        compose.onNodeWithContentDescription("Écouter le mix").assertDoesNotExist()
        compose.onNodeWithText("Avec mes favoris").assertDoesNotExist()
        compose.onNodeWithContentDescription("Voir la préparation du mix").performClick()
        compose.runOnIdle { assertEquals(1, procedure); assertEquals(0, otherActions) }
    }

    @Test fun readyCardOffersDirectPlaybackAndFavoritesWithoutOpeningDetails() {
        val plays = mutableListOf<Boolean>()
        var opened = 0
        compose.setContent { AuraTheme {
            WeeklyMixContent(ready, true, null, false, false, { opened++ }, {}, {}, {}, { plays.add(it) })
        } }
        compose.onNodeWithContentDescription("Écouter le mix").performClick()
        compose.onNodeWithText("Avec mes favoris").performClick()
        compose.runOnIdle { assertEquals(listOf(false, true), plays); assertEquals(0, opened) }
    }

    @Test fun initialLoadingThenReadyNeverPretendsToPrepareAnExistingMix() {
        var value by mutableStateOf<WeeklyMixData?>(null)
        compose.setContent { AuraTheme {
            WeeklyMixContent(value, true, null, false, false, {}, {}, {}, {}, {})
        } }
        compose.onNodeWithContentDescription("Chargement du mix").assertExists()
        compose.onNodeWithText("Chargement…").assertDoesNotExist()
        compose.onNodeWithText("Préparation en cours").assertDoesNotExist()
        compose.onNodeWithText("0 / 30").assertDoesNotExist()
        compose.onNodeWithContentDescription("Écouter le mix").assertDoesNotExist()
        compose.runOnIdle { value = ready }
        compose.onNodeWithContentDescription("Chargement du mix").assertDoesNotExist()
        compose.onNodeWithText("Préparation en cours").assertDoesNotExist()
        compose.onNodeWithContentDescription("Écouter le mix").assertExists()
    }

    @Test fun onlyConfirmedPendingOrPreparingStatusesShowPreparation() {
        var value by mutableStateOf<WeeklyMixData?>(null)
        var error by mutableStateOf<String?>("Connexion indisponible")
        compose.setContent { AuraTheme {
            WeeklyMixContent(value, true, error, false, false, {}, {}, {}, {}, {})
        } }
        compose.onNodeWithText("0 / 30").assertDoesNotExist()
        for (status in listOf("uninitialized", "unknown", "failed", "ready")) {
            compose.runOnIdle { value = WeeklyMixData(status = status); error = null }
            compose.onNodeWithText("Préparation en cours").assertDoesNotExist()
            compose.onNodeWithText("Préparation en attente").assertDoesNotExist()
            compose.onNodeWithText("0 / 30").assertDoesNotExist()
            compose.onNodeWithContentDescription("Écouter le mix").assertDoesNotExist()
        }
        compose.runOnIdle { value = WeeklyMixData(status = "pending") }
        compose.onNodeWithText("Préparation en attente").assertExists()
        compose.onNodeWithText("0 / 30").assertExists()
        compose.runOnIdle { value = WeeklyMixData(status = "preparing", readyCount = 12) }
        compose.onNodeWithText("Préparation en cours").assertExists()
        compose.onNodeWithText("12 / 30").assertExists()
    }
}
