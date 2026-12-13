package com.aura.music.ui.screens

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.aura.music.ui.theme.AuraTheme
import com.aura.music.data.repository.PhoneCleanupPlan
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
class StorageUiTest {
    @get:Rule val compose = createComposeRule()
    private val row = StorageRow("track:a", "Synthetic song", "Artist", 4096, false, true)

    @Test fun cleanupConfirmationExplicitlyNamesLocalCopiesAndNeverOffersEmptyDeletion() {
        compose.setContent { AuraTheme {
            PhoneCleanupDialog(PhoneCleanupPlan(null, emptyList(), true, 0), {}, { error("No eligible copies") })
        } }
        compose.onNodeWithText("Retirer de ce téléphone les copies déjà vérifiées dans le cloud. Les fichiers restent disponibles sur ton VPS.").assertExists()
        compose.onNodeWithText("Libérer l’espace").assertIsNotEnabled()
    }

    @Test fun cloudActionsAreGroupedAndPreserveStableTrackAndIsrcWithoutQuota() {
        val actions = mutableListOf<Pair<StorageRow, StorageAction>>()
        val track = row.copy(isrc = "GBDUW0000059")
        compose.setContent { AuraTheme {
            StorageContent(StorageLocation.Cloud, StorageUiState(false, true, listOf(track)), false,
                {}, {}, {}, { r, a -> actions += r to a })
        } }
        compose.onNodeWithText("Limite standard: 20 GB").assertDoesNotExist()
        compose.onNodeWithText("Libérer de l’espace").assertDoesNotExist()
        compose.onNodeWithContentDescription("Options pour Synthetic song").performClick()
        compose.onNodeWithText("Changer de version audio").assertExists()
        compose.onNodeWithText("Retirer du cloud").assertExists()
        compose.onNodeWithText("Conserver hors ligne").performClick()
        compose.runOnIdle { assertEquals(listOf(track to StorageAction.Download), actions) }
    }

    @Test fun phoneHasCleanupAndBackupButAutomaticCopiesCannotBeRemovedFromTheirMenu() {
        var cleanups = 0; var backups = 0
        compose.setContent { AuraTheme {
            StorageContent(StorageLocation.Phone, StorageUiState(false, true, listOf(row.copy(local = true, isProtected = true)), 1), false,
                {}, { cleanups++ }, { backups++ }, { _, _ -> error("Protected copy must not be deleted") })
        } }
        compose.onNodeWithText("Libérer de l’espace").performClick()
        compose.onNodeWithText("1 titres à sauvegarder").performClick()
        compose.runOnIdle { assertEquals(1, cleanups); assertEquals(1, backups) }
        // The backup filter excludes cloud-backed files. Restore all before inspecting the row.
        compose.onNodeWithText("Tout afficher").performClick()
        compose.onNodeWithContentDescription("Options pour Synthetic song").performClick()
        compose.onNodeWithText("Conservé automatiquement").assertIsNotEnabled()
    }

    @Test fun unavailableCloudKeepsLocalFilesAndDisablesCleanupAndBackup() {
        compose.setContent { AuraTheme {
            StorageContent(StorageLocation.Phone, StorageUiState(false, false, listOf(row.copy(local = true)), null, true), false,
                {}, { error("No cloud proof") }, { error("No cloud proof") }, { _, _ -> })
        } }
        compose.onNodeWithText("Synthetic song").assertExists()
        compose.onNodeWithText("Copies cloud non vérifiées").assertExists()
        compose.onNodeWithText("Libérer de l’espace").assertIsNotEnabled()
        compose.onNodeWithText("— titres à sauvegarder").assertIsNotEnabled()
        compose.onNodeWithText("Rechercher un titre").performTextInput("missing")
        compose.waitForIdle()
        compose.onNodeWithText("Aucun fichier à afficher").assertExists()
    }
}
