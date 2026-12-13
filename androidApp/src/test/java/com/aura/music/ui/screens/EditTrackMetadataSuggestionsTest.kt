package com.aura.music.ui.screens

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.TrackSummary
import com.aura.music.ui.theme.AuraTheme
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditTrackMetadataSuggestionsTest {
    @get:Rule val compose = createComposeRule()
    private val track = TrackListRow("fixture", null, null, "LONDON", "Ancien artiste", null,
        null, 159_000L, null, false, createdAt = 123, updatedAt = 456)
    private val list get() = compose.onNodeWithTag("edit_metadata_list")

    @Before fun allowScrollingFrames() { compose.mainClock.autoAdvance = true }

    private fun suggestion(artist: String) = TrackSummary("suggestion", "LONDON", artist,
        "Nouvel album", 159_000, "content://fixture/new-cover")

    private fun show(
        search: suspend (String) -> List<TrackSummary>,
        save: suspend (TrackMetadataDraft) -> Result<TrackListRow> = { error("No save expected") },
        dismiss: () -> Unit = {},
        updated: (TrackListRow) -> Unit = {}
    ) {
        compose.setContent { AuraTheme {
            EditTrackMetadataSheet(track, { listOf("Ancien artiste") }, search, save,
                canWriteFileTags = true, onDismiss = dismiss, onTrackUpdated = updated)
            SideEffect { ShadowDialog.getLatestDialog()?.window?.setLayout(800, 1_600) }
        } }
    }

    private fun waitForTopText(text: String) {
        // Let asynchronous IO and the sheet animation settle before inspecting
        // the first result; never scroll to a node that has not arrived yet.
        list.performScrollToIndex(0)
        compose.mainClock.advanceTimeBy(500)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun edit(label: String, value: String) {
        list.performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performTextReplacement(value)
        compose.mainClock.advanceTimeByFrame()
    }

    private fun capture() {
        val root = generateSequence<File>(File(requireNotNull(System.getProperty("user.dir"))).absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() }
        val output = File(root, "scratch/library-metadata/ui/refreshed-suggestions.png").apply { requireNotNull(parentFile).mkdirs() }
        compose.runOnIdle {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
            val view = (ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window ?: activity.window).decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun changingArtistRefreshesSuggestionsAndCoverBeforeASingleSave() {
        val requests = ConcurrentLinkedQueue<String>()
        var saved: TrackMetadataDraft? = null
        var saveCount = 0
        var dismissed = false
        var returned: TrackListRow? = null
        show(search = { query -> requests.add(query); listOf(suggestion(query.removePrefix("LONDON "))) },
            save = { draft ->
                saveCount++; saved = draft
                Result.success(track.copy(artistName = draft.artistNames.joinToString(", "), coverUri = draft.coverUriOrUrl))
            }, dismiss = { dismissed = true }, updated = { returned = it })
        waitForTopText("Ancien artiste • Nouvel album")
        edit("Artiste principal", "Khali")
        waitForTopText("Khali • Nouvel album")
        capture()
        compose.runOnIdle { assertNull(saved); assertEquals(0, saveCount) }
        list.performScrollToNode(hasText("Appliquer"))
        compose.onNodeWithText("Appliquer").performClick()
        list.performScrollToNode(hasText("Enregistrer"))
        compose.onNodeWithText("Enregistrer").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle {
            assertEquals(listOf("LONDON Ancien artiste", "LONDON Khali"), requests.toList())
            assertEquals(1, saveCount)
            assertEquals(listOf("Khali"), saved!!.artistNames)
            assertEquals("content://fixture/new-cover", saved!!.coverUriOrUrl)
            assertEquals("Nouvel album", saved!!.albumTitle)
            assertEquals(123L, returned!!.createdAt)
            assertTrue(dismissed)
        }
    }

    @Test fun titleAndGuestEditsAreDebouncedAndALateSearchCannotReplaceNewResults() {
        val requests = ConcurrentLinkedQueue<String>()
        val releaseOld = CompletableDeferred<Unit>()
        show(search = { query ->
            requests.add(query)
            if (query == "LONDON lente") withContext(NonCancellable) { releaseOld.await() }
            listOf(suggestion(query))
        })
        waitForTopText("LONDON Ancien artiste • Nouvel album")
        edit("Artiste principal", "lente")
        compose.mainClock.advanceTimeBy(500)
        compose.waitUntil(5_000) { requests.contains("LONDON lente") }
        // Freeze only the debounce interval, without a scroll action inside it.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Artiste principal").performTextReplacement("Kh")
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("Artiste principal").performTextReplacement("Khali")
        compose.mainClock.autoAdvance = true
        waitForTopText("LONDON Khali • Nouvel album")
        compose.runOnIdle { releaseOld.complete(Unit) }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("LONDON Khali • Nouvel album").assertExists()
        edit("Titre", "Autre titre")
        waitForTopText("Autre titre Khali • Nouvel album")
        list.performScrollToNode(hasText("Ajouter un artiste"))
        compose.onNodeWithText("Ajouter un artiste").performClick()
        edit("Artiste 2", "Josman")
        waitForTopText("Autre titre Khali Josman • Nouvel album")
        compose.runOnIdle {
            assertFalse(requests.contains("LONDON Kh"))
            assertEquals("Autre titre Khali Josman", requests.last())
        }
    }

    @Test fun searchFailureLeavesManualEditingAndSavingAvailable() {
        var draft: TrackMetadataDraft? = null
        show(search = { throw IllegalStateException("Network unavailable") }, save = {
            draft = it; Result.success(track)
        })
        waitForTopText("Suggestions indisponibles pour le moment. Tu peux continuer la modification.")
        edit("Titre", "Titre corrigé")
        list.performScrollToNode(hasText("Enregistrer"))
        compose.onNodeWithText("Enregistrer").assertIsEnabled().performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals("Titre corrigé", draft!!.title) }
    }
}
