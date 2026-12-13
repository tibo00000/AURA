package com.aura.music.ui.screens

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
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
class PlayerEditingUiTest {
    @get:Rule val compose = createComposeRule()
    private fun capture(name: String) {
        val root = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() }
        val output = File(root, "scratch/player-editing/ui/$name.png").apply { parentFile.mkdirs() }
        compose.runOnIdle {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
            val view = (ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window ?: activity.window).decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    @Test fun timerPresetsSetTheRequestedDurations() {
        var minutes: Int? = null
        var dismissed = false
        compose.setContent { AuraTheme {
            SleepTimerDialog(null, false, { value, end -> assertFalse(end); minutes = value }, {}, {}, { dismissed = true })
        } }
        capture("timer")
        for ((label, expected) in listOf("5 min" to 5,"10 min" to 10,"20 min" to 20,"1 h" to 60)) {
            compose.onNodeWithText(label).performClick()
            compose.runOnIdle { assertEquals(expected, minutes); assertTrue(dismissed) }
        }
    }
    @Test fun artistsCanBeAddedEditedAndRemovedWithoutSplittingAName() {
        var fields by mutableStateOf(listOf(ArtistNameField(name = "SDM"), ArtistNameField(name = "Earth, Wind & Fire")))
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                AuraTheme { Surface { TrackArtistFields(fields, { fields = it }) } }
            }
        }
        capture("artists-large-font")
        compose.onNodeWithText("Ajouter un artiste").performClick()
        compose.onNodeWithText("Artiste 3").performTextInput("Josman")
        compose.runOnIdle { assertEquals(listOf("SDM","Earth, Wind & Fire","Josman"), fields.map { it.name }) }
        compose.onNodeWithContentDescription("Retirer Earth, Wind & Fire").performClick()
        compose.runOnIdle { assertEquals(listOf("SDM","Josman"), fields.map { it.name }) }
    }
    @Test fun sortMenuExposesTheRealDateCriterionAndSelectsTheSort() {
        var selected by mutableStateOf(PlaylistSort.PlaylistOrder)
        compose.setContent { AuraTheme { Surface { Column { PlaylistSortOptions(selected, { selected = it }, {}) } } } }
        capture("playlist-sort")
        compose.onNodeWithText("Plus récents").performClick()
        compose.runOnIdle { assertEquals(PlaylistSort.Newest, selected) }
        compose.onNodeWithText("Artiste").performClick()
        compose.runOnIdle { assertEquals(PlaylistSort.Artist, selected) }
        compose.onNodeWithText("Plus récents : date d’ajout à la source si disponible, sinon à Aura.").assertExists()
    }
}
