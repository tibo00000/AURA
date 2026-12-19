package com.aura.music.ui.screens

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aura.music.data.network.YtmCandidateDto
import com.aura.music.ui.components.FixDialogWindowSize
import com.aura.music.ui.theme.AuraTheme
import org.junit.Assert.assertEquals
import org.junit.Before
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
class ResolveAudioVersionDialogTest {
    @get:Rule val compose = createComposeRule()

    @Before fun pauseAnimations() { compose.mainClock.autoAdvance = false }

    @Test fun emptyYouTubeOffersSoundCloudFallbackAndSubmitsSoundCloudChoice() {
        var chosen: YtmCandidateDto? = null
        compose.setContent {
            AuraTheme {
                ResolveAudioVersionDialogContent(
                    trackTitle = "Shenmue",
                    trackArtist = "PNL",
                    ytCandidates = emptyList(),
                    searchSoundCloudCandidates = {
                        Result.success(
                            listOf(
                                YtmCandidateDto(
                                    videoId = "726423301",
                                    title = "Shenmue",
                                    artist = "PNL",
                                    duration = "4:09",
                                    provider = "soundcloud",
                                    likesCount = 18288
                                )
                            )
                        )
                    },
                    onSelectCandidate = { chosen = it },
                    onDismiss = {}
                )
                FixDialogWindowSize()
            }
        }
        compose.onNodeWithText("Aucun résultat sur YouTube").assertExists()
        compose.onNodeWithText("Chercher sur SoundCloud").performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Shenmue").assertExists()
        compose.onNodeWithText("18,3 k").assertExists()
        compose.onNodeWithText("Choisir").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle {
            assertEquals("soundcloud", chosen?.provider)
            assertEquals("726423301", chosen?.videoId)
        }
    }

    @Test fun populatedYouTubeListIncludesFallbackLinkAtBottom() {
        compose.setContent {
            AuraTheme {
                ResolveAudioVersionDialogContent(
                    trackTitle = "Autre monde",
                    trackArtist = "PNL",
                    ytCandidates = listOf(YtmCandidateDto("yt1", "Autre Monde (Cover)", "Lucas")),
                    searchSoundCloudCandidates = {
                        Result.success(listOf(YtmCandidateDto("726423508", "Autre monde", "PNL", provider = "soundcloud", likesCount = 966)))
                    },
                    onSelectCandidate = {},
                    onDismiss = {}
                )
                FixDialogWindowSize()
            }
        }
        compose.onNodeWithText("Autre Monde (Cover)").assertExists()
        compose.onNodeWithText("Chercher sur SoundCloud").performClick()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("966").assertExists()
    }
}
