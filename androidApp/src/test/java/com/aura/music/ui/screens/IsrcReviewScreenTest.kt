package com.aura.music.ui.screens

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.aura.music.core.AuthSessionManager
import com.aura.music.data.local.TrackEntity
import com.aura.music.data.metadata.IsrcEnrichmentProgress
import com.aura.music.data.metadata.IsrcReviewChoice
import com.aura.music.data.metadata.IsrcReviewEntry
import com.aura.music.data.network.TrackSummary
import com.aura.music.ui.components.LibraryEnrichmentBanner
import com.aura.music.ui.theme.AuraTheme
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IsrcReviewScreenTest {
    @get:Rule val compose = createComposeRule()
    private val track = TrackEntity("local-A", null, null, "Around the World (Live)", "around the world live", "Daft Punk",
        displayAlbumTitle = "Alive 2007", durationMs = 180_000, canonicalAudioSourceType = "local", isLiked = true,
        isDownloadedByAura = false, createdAt = 1, updatedAt = 2)
    private val row = TrackSummary("deezer:42", track.title, track.displayArtistName, track.displayAlbumTitle, 180_000, null,
        isrc = "GBDUW0000059")
    private val list get() = compose.onNodeWithTag("isrc_review_list")

    @Test fun reviewShowsTargetVersionAndCatalogueCodeAndKeepsActionsSeparate() {
        var chosen: TrackSummary? = null
        var leave = 0
        var query by mutableStateOf("Around the World Daft Punk")
        var searched: String? = null
        compose.setContent { AuraTheme {
            IsrcReviewContent(track, listOf(row), false, false, query, null, null, 12, false,
                onQuery = { query = it }, onSearch = { searched = query }, onConfirm = { chosen = it },
                onLeave = { leave++ }, onRefresh = {}, onNavigateBack = {})
        } }
        compose.onNodeWithText("12 morceaux à vérifier").assertExists()
        capture("review")
        list.performScrollToNode(hasText("Choisir cet enregistrement"))
        compose.onNodeWithText("ISRC : GBDUW0000059").assertExists()
        compose.onNodeWithText("Choisir cet enregistrement").performClick()
        compose.runOnIdle { assertNull(chosen) }
        compose.onNodeWithText("Confirmer").performClick()
        compose.runOnIdle { assertEquals(row, chosen); assertEquals(0, leave) }
        list.performScrollToNode(hasText("Titre et artiste"))
        compose.onNodeWithText("Titre et artiste").performTextReplacement("Daft Punk Alive")
        compose.onNodeWithText("Rechercher").performClick()
        compose.runOnIdle { assertEquals("Daft Punk Alive", searched) }
        list.performScrollToNode(hasText("Laisser sans ISRC"))
        compose.onNodeWithText("Laisser sans ISRC").performClick()
        compose.runOnIdle { assertEquals(1, leave) }
    }

    @Test fun pendingEmptyErrorAndSavingStatesProvideRecoveryAndPreventDoubleChoice() {
        var target by mutableStateOf<TrackEntity?>(null)
        var pending by mutableStateOf(true)
        var saving by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
        var refresh = 0
        compose.setContent { AuraTheme {
            IsrcReviewContent(target, emptyList(), false, saving, "Song", error, null, 0, pending,
                onQuery = {}, onSearch = {}, onConfirm = { fail("Disabled") }, onLeave = { fail("Disabled") },
                onRefresh = { refresh++ }, onNavigateBack = {})
        } }
        compose.onNodeWithText("L'analyse automatique est en cours. Les morceaux à vérifier apparaîtront ici.").assertExists()
        compose.onNodeWithText("Actualiser la liste").performClick()
        compose.runOnIdle { assertEquals(1, refresh); pending = false }
        compose.onNodeWithText("Tous les choix ont été traités. Les morceaux laissés sans ISRC ne seront plus proposés.").assertExists()
        compose.runOnIdle { target = track; saving = true; error = "Catalogue indisponible. Réessayez." }
        list.performScrollToNode(hasText("Laisser sans ISRC"))
        compose.onNodeWithText("Laisser sans ISRC").assertIsNotEnabled()
        list.performScrollToIndex(0)
        compose.onNodeWithText("Catalogue indisponible. Réessayez.").assertExists()
    }

    @Test fun completedScreenKeepsNavigationAndExplainsDurableDecisions() {
        compose.setContent { AuraTheme {
            IsrcReviewContent(null, emptyList(), false, false, "", null, null, 0, false,
                onQuery = {}, onSearch = {}, onConfirm = {}, onLeave = {}, onRefresh = {}, onNavigateBack = {})
        } }
        compose.onNodeWithText("Identifier les morceaux").assertIsDisplayed()
        compose.onNodeWithText("Tous les choix ont été traités. Les morceaux laissés sans ISRC ne seront plus proposés.").assertIsDisplayed()
        capture("done")
    }

    @Test fun providerFailureOffersRefreshAndSearchWithoutChangingTheTarget() {
        var retries = 0
        compose.setContent { AuraTheme {
            IsrcReviewContent(track, emptyList(), false, false, "Song", "Catalogue indisponible. Réessayez.", null, 1, false,
                onQuery = {}, onSearch = { retries++ }, onConfirm = {}, onLeave = {}, onRefresh = { retries++ }, onNavigateBack = {})
        } }
        compose.onNodeWithText("Identifier les morceaux").assertIsDisplayed()
        compose.onNodeWithText("Catalogue indisponible. Réessayez.").assertIsDisplayed()
        capture("error")
        compose.onNodeWithText("Actualiser la liste").performClick()
        list.performScrollToNode(hasText("Rechercher"))
        compose.onNodeWithText("Rechercher").performClick()
        compose.runOnIdle { assertEquals(2, retries) }
    }

    @Test fun reviewBannerRemainsAccessibleAfterThePreviousStageWasDismissed() {
        val owner = AuthSessionManager.Scope("A", 1)
        var progress by mutableStateOf(IsrcEnrichmentProgress(owner, "completed", 100, 100, 35))
        var opens = 0
        compose.setContent { AuraTheme { LibraryEnrichmentBanner(progress, onReview = { opens++ }, onSettings = {}) } }
        compose.onNodeWithText("Fermer").performClick()
        compose.runOnIdle { progress = progress.copy(localReview = true, review = 12) }
        compose.onNodeWithText("Vérifier (12)").performClick()
        compose.runOnIdle { assertEquals(1, opens) }
        capture("banner")
    }

    @Test fun historyShowsTheRecordedChoiceAndMarksDifferentTitlesWithoutInventingLegacyChoices() {
        val selected = IsrcReviewChoice("deezer:42", "Get Lucky", "Daft Punk", "Random Access Memories", 180000, "GBDUW0000059")
        val entry = IsrcReviewEntry(track.copy(isrc = selected.isrc), "resolved", selected, 100)
        val legacy = IsrcReviewEntry(track.copy(id = "legacy", title = "BOKeTE", displayArtistName = "Bad Bunny", isrc = "FR9W12600001"), "resolved", null, null)
        var clicked: IsrcReviewEntry? = null
        compose.setContent { AuraTheme {
            IsrcHistoryContent(listOf(entry, legacy), "", false, null, null,
                onQuery = {}, onSelect = { clicked = it }, onNavigateBack = {})
        } }
        compose.onNodeWithText("Get Lucky — Daft Punk").assertExists()
        compose.onNodeWithText("Titre différent").assertExists()
        capture("history")
        compose.onAllNodesWithText("Revoir l'identification")[0].performClick()
        compose.runOnIdle { assertEquals(entry, clicked) }
        compose.onNodeWithTag("isrc_history_list").performScrollToNode(hasText("Choix d'origine non mémorisé : seul l'ISRC a été conservé."))
        compose.onNodeWithText("Choix d'origine non mémorisé : seul l'ISRC a été conservé.").assertIsDisplayed()
    }

    @Test fun differentTitleIsVisibleInProposalAndConfirmationAndCancelDoesNotWrite() {
        val different = row.copy(title = "Get Lucky", durationMs = null)
        var saved = 0; var skipped = 0
        compose.setContent { AuraTheme {
            IsrcReviewContent(track, listOf(different), false, false, "Daft Punk", null, null, 1, false,
                onQuery = {}, onSearch = {}, onConfirm = { saved++ }, onLeave = { fail("Not a rejection") },
                onRefresh = {}, onNavigateBack = {}, onSkip = { skipped++ })
        } }
        list.performScrollToNode(hasText("Titre différent"))
        compose.onNodeWithText("Durée inconnue", substring = true).assertExists()
        list.performScrollToNode(hasText("Choisir cet enregistrement"))
        compose.onNodeWithText("Choisir cet enregistrement").performClick()
        compose.onNodeWithText("Choix : Get Lucky — Daft Punk").assertExists()
        compose.runOnIdle { assertEquals(0, saved) }
        capture("confirmation")
        compose.onNodeWithText("Annuler").performClick()
        list.performScrollToNode(hasText("Passer ce morceau pour le moment"))
        compose.onNodeWithText("Passer ce morceau pour le moment").performClick()
        compose.runOnIdle { assertEquals(0, saved); assertEquals(1, skipped) }
    }

    @Test fun legacyLookupIsClearlyLabelledAndDifferentTitleFilterIsAccessible() {
        val lookup = IsrcReviewChoice("deezer:42", "Harder, Better, Faster, Stronger", "Daft Punk", "Discovery", 180000, "GBDUW0000059")
        val entry = IsrcReviewEntry(track.copy(isrc = lookup.isrc), "resolved", null, null, lookup, "different_title")
        var filtered by mutableStateOf(false)
        compose.setContent { AuraTheme {
            IsrcHistoryContent(listOf(entry), "", false, null, null,
                onQuery = {}, onSelect = {}, onNavigateBack = {}, onlyDifferent = filtered, onDifferent = { filtered = it },
                verification = "Vérification des anciens ISRC : 1/1 · 1 titres différents")
        } }
        compose.onNodeWithText("Retrouvé par ISRC").assertExists()
        compose.onNodeWithText("Harder, Better, Faster, Stronger — Daft Punk").assertExists()
        compose.onNodeWithText("Titre différent").assertExists()
        compose.onNodeWithText("Votre choix").assertDoesNotExist()
        compose.onNodeWithText("Titres différents").performClick()
        compose.runOnIdle { assertTrue(filtered) }
        capture("isrc-lookup")
    }

    private fun capture(name: String) {
        compose.mainClock.advanceTimeBy(500)
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir"))).absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() }
        val output = File(root, "reports/local/isrc-review-recovery/ui-$name.png").apply { parentFile!!.mkdirs() }
        compose.runOnIdle {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
            val view = (ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window ?: activity.window).decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
