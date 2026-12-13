package com.aura.music.ui.screens

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.ui.theme.DeepBlack
import com.aura.music.ui.theme.DarkGraphite
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.io.File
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
class DownloadJobProgressUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun unknownAndInvalidProgressNeverClaimZeroPercent() {
        var value by mutableStateOf<Float?>(null)
        compose.setContent { AuraTheme { DownloadJobProgress(value) } }
        for (next in listOf(null, 0f, -5f, Float.NaN, Float.POSITIVE_INFINITY)) {
            compose.runOnIdle { value = next }
            compose.onNodeWithText("Préparation…").assertExists()
            compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo,
                ProgressBarRangeInfo.Indeterminate)).assertExists()
            compose.onNodeWithText("0 %").assertDoesNotExist()
        }
        capture("unknown")
    }

    @Test fun knownProgressShowsTheReportedValueAndClampsOvershoot() {
        var value by mutableFloatStateOf(42f)
        compose.setContent { AuraTheme { Box(Modifier.fillMaxSize().background(DeepBlack).padding(20.dp)) {
            Box(Modifier.width(240.dp).background(DarkGraphite).padding(16.dp)) { DownloadJobProgress(value) }
        } } }
        compose.onNodeWithText("42 %").assertExists()
        compose.onNodeWithText("En cours").assertExists()
        capture("reported-42")
        compose.runOnIdle { value = 140f }
        compose.onNodeWithText("100 %").assertExists()
        compose.onNodeWithText("140 %").assertDoesNotExist()
        capture("bounded-100")
    }

    private fun capture(name: String) {
        val root = generateSequence(File(requireNotNull(System.getProperty("user.dir"))).absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() }
        val bitmap = compose.runOnIdle {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
            val view = activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        val output = File(root,"scratch/download-progress/$name.png").apply { parentFile!!.mkdirs() }
        output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
        bitmap.recycle()
    }
}
