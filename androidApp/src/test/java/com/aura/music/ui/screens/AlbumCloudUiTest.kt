package com.aura.music.ui.screens

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.aura.music.data.download.AlbumCloudProgress
import com.aura.music.ui.theme.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34], application=Application::class, qualifiers="w411dp-h891dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumCloudUiTest {
    @get:Rule val compose=createComposeRule()

    @Test fun iconOnlyActionsShowActualPreparationAndOnlyThenCloudCompletion() {
        var progress by mutableStateOf(AlbumCloudProgress(2,12,completeList=true))
        var requests=0;var plays=0;var shuffles=0
        compose.setContent { AuraTheme {
            Column(Modifier.fillMaxSize().background(DeepBlack)) {
                AlbumHeroSection("Passages",null,"Artiste exemple",null,"2026",12,2,false,{})
                AlbumActionBar(true,true,progress,{plays++},{shuffles++},{requests++;progress=progress.copy(preparing=true)},{})
            }
        } }
        compose.onNodeWithText("Play").assertDoesNotExist()
        capture("idle")
        compose.onNodeWithContentDescription("Lire l’album").performClick()
        compose.onNodeWithContentDescription("Lecture aléatoire").performClick()
        compose.onNodeWithContentDescription("Télécharger tout l’album dans le cloud AURA").performClick()
        compose.onNodeWithContentDescription("Préparation de l’album en cours").assertIsNotEnabled()
        compose.onNodeWithText("2/12").assertExists()
        compose.runOnIdle { assertEquals(1,requests);assertEquals(1,plays);assertEquals(1,shuffles)
            progress=progress.copy(ready=12,preparing=false) }
        compose.onNodeWithContentDescription("Album disponible dans le cloud AURA").assertIsNotEnabled()
        capture("ready")
    }

    @Test @Config(qualifiers="w320dp-h760dp-xhdpi")
    fun partialErrorAndResolutionRemainActionableAtNarrowWidthAndLargeText() {
        var progress by mutableStateOf(AlbumCloudProgress(10,12,failed=true,completeList=true))
        var retries=0;var resolution=""
        compose.setContent { AuraTheme {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
                androidx.compose.ui.unit.Density(2f,1.3f)) {
                Box(Modifier.fillMaxSize().background(DeepBlack)) {
                    AlbumActionBar(true,true,progress,{},{},{retries++},{resolution=it})
                }
            }
        } }
        compose.onNodeWithContentDescription("Réessayer les titres manquants").performClick()
        compose.runOnIdle { assertEquals(1,retries);progress=progress.copy(resolutionJobId="job-test") }
        compose.onNodeWithContentDescription("Choisir la version audio manquante").performClick()
        compose.runOnIdle { assertEquals("job-test",resolution) }
        capture("resolution-small-large-text")
    }

    private fun capture(name:String) {
        val root=generateSequence(File(System.getProperty("user.dir")).absoluteFile) {it.parentFile}
            .first {File(it,"settings.gradle.kts").exists()}
        val output=File(root,"scratch/album-cloud/$name.png").apply {parentFile!!.mkdirs()}
        compose.runOnIdle {
            val activity=ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
            val view=activity.window.decorView
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            output.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        }
    }
}
