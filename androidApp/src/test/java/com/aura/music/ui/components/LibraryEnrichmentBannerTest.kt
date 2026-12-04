package com.aura.music.ui.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.aura.music.core.AuthSessionManager
import com.aura.music.data.metadata.IsrcEnrichmentProgress
import com.aura.music.ui.theme.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryEnrichmentBannerTest {
    @get:Rule val compose = createComposeRule()
    private val owner = AuthSessionManager.Scope("A",1)
    private fun capture(name: String) {
        val root = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .first { File(it,"settings.gradle.kts").exists() }
        val file = File(root,"reports/local/isrc-l5/ui-$name.png").apply { parentFile!!.mkdirs() }
        compose.runOnIdle {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
            val view = activity.window.decorView
            val image = Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }
        }
    }
    @Test fun progressIsRealAndPlaybackRemainsUsableDuringPauseAndCompletion() {
        var progress by mutableStateOf(IsrcEnrichmentProgress(owner,"running",1200,320,246))
        var plays = 0; var settings = 0
        compose.setContent { AuraTheme { Column(Modifier.fillMaxSize().background(DeepBlack)) {
            LibraryEnrichmentBanner(progress) { settings++ }
            Button(onClick = { plays++ }) { Text("Lire ma musique") }
        } } }
        compose.onNodeWithText("320 / 1200 morceaux analysés · 246 ISRC ajoutés").assertExists()
        compose.onNodeWithText("Lire ma musique").performClick()
        compose.runOnIdle { assertEquals(1,plays) }; capture("running")
        compose.runOnIdle { progress = progress.copy(phase="waiting_network") }
        compose.onNodeWithText("Paramètres").performClick()
        compose.runOnIdle { assertEquals(1,settings) }
        compose.onNodeWithText("Détails").performClick(); capture("waiting")
        compose.runOnIdle { progress = progress.copy(phase="completed",analysed=1200,review=3) }
        compose.onNodeWithText("Certains morceaux peuvent rester sans ISRC. Vos morceaux et versions sont conservés. 3 rapprochements restent à vérifier.").assertExists()
        capture("completed")
        compose.onNodeWithText("Fermer").performClick()
        compose.onNodeWithText("Informations musicales actualisées").assertDoesNotExist()
        compose.onNodeWithText("Lire ma musique").assertExists()
    }
    @Test fun emptyLibraryHasNoPermanentBannerAndNewAccountResetsDismissal() {
        var progress by mutableStateOf(IsrcEnrichmentProgress(owner,"completed",1,1,1))
        compose.setContent { AuraTheme { LibraryEnrichmentBanner(progress) {} } }
        compose.onNodeWithText("Fermer").performClick()
        compose.runOnIdle { progress = progress.copy(owner=AuthSessionManager.Scope("B",2)) }
        compose.onNodeWithText("Informations musicales actualisées").assertExists()
        compose.runOnIdle { progress = progress.copy(total=0,analysed=0,added=0) }
        compose.onNodeWithText("Informations musicales actualisées").assertDoesNotExist()
    }
}
