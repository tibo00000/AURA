package com.aura.music.ui.components

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.aura.music.data.network.YtmCandidateDto
import com.aura.music.ui.theme.AuraTheme
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReassignAudioVersionDialogTest {
    @get:Rule val compose = createComposeRule()

    @Before fun pauseAnimations() { compose.mainClock.autoAdvance = false }

    @Test fun editingTheDefaultSearchAfterResultsArriveDoesNotCrash() {
        val searched = mutableListOf<String>()
        compose.setContent { AuraTheme {
            ReassignAudioVersionDialogContent(
                initialTitle = "Titre", initialArtist = "Artiste", userToken = "fixture",
                searchCandidates = { query ->
                    searched.add(query)
                    Result.success(listOf(YtmCandidateDto("video", "Version $query", "Artiste")))
                },
                reassignAudio = { Result.success("job") }, onDismiss = {}
            )
            FixDialogWindowSize()
        } }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Version Artiste Titre").assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("autre version")
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Version autre version").assertExists()
        compose.onNodeWithContentDescription("Effacer").performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Aucune proposition trouvée pour cette recherche.").assertExists()
        compose.runOnIdle { assertEquals(listOf("Artiste Titre", "autre version"), searched) }
    }

    @Test fun failedSearchDuplicateResultsAndSubmissionFailureCanBeRecovered() {
        val completion = CompletableDeferred<Result<String>>()
        var submissions = 0
        var dismissed = false
        var accepted: String? = null
        compose.setContent { AuraTheme {
            ReassignAudioVersionDialogContent(
                initialTitle = "Titre", initialArtist = "Artiste", userToken = "fixture",
                searchCandidates = { query ->
                    if (query == "Artiste Titre") Result.failure(Exception("Recherche indisponible"))
                    else Result.success(listOf(
                        YtmCandidateDto("", "Invalide", "Artiste"),
                        YtmCandidateDto("video", "Version choisie", "Artiste"),
                        YtmCandidateDto("video", "Doublon", "Artiste")
                    ))
                },
                reassignAudio = {
                    assertEquals("video", it.videoId)
                    submissions++
                    if (submissions == 1) Result.failure(Exception("Choix refusé")) else completion.await()
                },
                onDismiss = { dismissed = true }, onAudioReassigned = { accepted = it }
            )
            FixDialogWindowSize()
        } }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Recherche indisponible").assertExists()
        compose.onNodeWithText("Aucune proposition trouvée pour cette recherche.").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextReplacement("version live")
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Version choisie").assertExists()
        compose.onNodeWithText("Doublon").assertDoesNotExist()
        compose.onNodeWithText("Invalide").assertDoesNotExist()
        compose.onAllNodesWithText("Choisir").assertCountEquals(1)
        compose.onNodeWithText("Choisir").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Choix refusé").assertExists()
        compose.onNodeWithText("Choisir").assertIsEnabled().performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("version live").assertIsNotEnabled()
        compose.onNodeWithText("Annuler").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(2, submissions); assertFalse(dismissed); completion.complete(Result.success("job")) }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals("job", accepted); assertTrue(dismissed) }
    }

    @Test fun rapidTypingCancelsSearchAndLateResultsCannotReplaceTheLatestChoice() {
        val searched = mutableListOf<String>()
        var selected: String? = null
        compose.setContent { AuraTheme {
            ReassignAudioVersionDialogContent(
                initialTitle = "Titre", initialArtist = "Artiste", userToken = "fixture",
                searchCandidates = { query ->
                    searched.add(query)
                    if (query == "lente") withContext(NonCancellable) { delay(1_500) }
                    Result.success(listOf(YtmCandidateDto(query, "Version $query", "Artiste")))
                },
                reassignAudio = { selected = it.videoId; Result.success("job") }, onDismiss = {}
            )
            FixDialogWindowSize()
        } }
        compose.mainClock.advanceTimeBy(600)
        compose.onNode(hasSetTextAction()).performTextReplacement("lente")
        compose.mainClock.advanceTimeBy(500)
        compose.onNode(hasSetTextAction()).performTextReplacement("rap")
        compose.mainClock.advanceTimeBy(100)
        compose.onNode(hasSetTextAction()).performTextReplacement("rapide")
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Version rapide").assertExists()
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithText("Version rapide").assertExists()
        compose.onNodeWithText("Version lente").assertDoesNotExist()
        compose.onNodeWithText("Choisir").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle {
            assertEquals(listOf("Artiste Titre", "lente", "rapide"), searched)
            assertEquals("rapide", selected)
        }
    }

    @Test fun cancellingAndReopeningStartsFromTheDefaultQuery() {
        var show by mutableStateOf(true)
        var searchCount = 0
        var cancelled = false
        compose.setContent { AuraTheme {
            if (show) {
            ReassignAudioVersionDialogContent(
                initialTitle = "Titre", initialArtist = "Artiste", userToken = "fixture",
                searchCandidates = { query ->
                    searchCount++
                    if (query == "en cours") try { delay(5_000) } finally { cancelled = true }
                    Result.success(listOf(YtmCandidateDto("video", "Version $query", "Artiste")))
                },
                reassignAudio = { fail("Annuler ne doit pas soumettre de choix"); Result.success("job") },
                onDismiss = { show = false }
            )
            FixDialogWindowSize()
            }
        } }
        compose.mainClock.advanceTimeBy(600)
        compose.onNode(hasSetTextAction()).performTextReplacement("en cours")
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Annuler").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertTrue(cancelled); show = true }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Version Artiste Titre").assertExists()
        compose.runOnIdle { assertEquals(3, searchCount) }
    }

    @Test fun soundCloudFallbackShowsLikesReturnsToYouTubeWithoutRefetchAndSubmitsProvider() {
        var ytCalls = 0
        var scCalls = 0
        var chosen: YtmCandidateDto? = null
        compose.setContent { AuraTheme {
            ReassignAudioVersionDialogContent(
                initialTitle = "Autre monde",
                initialArtist = "PNL",
                userToken = "fixture",
                searchCandidates = {
                    ytCalls++
                    Result.success(listOf(YtmCandidateDto("yt1", "Autre Monde (Slowed)", "CloudVibes", duration = "5:26")))
                },
                searchSoundCloudCandidates = {
                    scCalls++
                    Result.success(
                        listOf(
                            YtmCandidateDto(
                                videoId = "726423508",
                                title = "Autre monde",
                                artist = "PNL",
                                duration = "4:41",
                                provider = "soundcloud",
                                likesCount = 31622,
                                sourceUrl = "https://soundcloud.com/pnl/autre-monde"
                            )
                        )
                    )
                },
                reassignAudio = { chosen = it; Result.success("job_sc") },
                onDismiss = {}
            )
            FixDialogWindowSize()
        } }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Autre Monde (Slowed)").assertExists()
        compose.onNodeWithText("Chercher sur SoundCloud").performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Autre monde").assertExists()
        compose.onNodeWithText("31,6 k").assertExists()
        compose.onNodeWithText("YouTube").performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Autre Monde (Slowed)").assertExists()
        compose.runOnIdle { assertEquals(1, ytCalls); assertEquals(1, scCalls) }
        compose.onNodeWithText("Chercher sur SoundCloud").performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Choisir").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle {
            assertEquals("soundcloud", chosen?.provider)
            assertEquals("726423508", chosen?.videoId)
        }
    }
}

// Robolectric's wrap-content dialog keeps remeasuring a fractional fillMaxHeight.
// A fixed window reproduces the bounded viewport supplied by Android on a phone.
@androidx.compose.runtime.Composable
internal fun FixDialogWindowSize() {
    SideEffect { ShadowDialog.getLatestDialog()?.window?.setLayout(800, 1_600) }
}
