package com.aura.music.ui.screens

import android.app.Application
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.aura.music.ui.theme.AuraTheme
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
class SettingsOverviewUiTest {
    @get:Rule val compose = createComposeRule()
    @Test fun essentialDestinationsAndManualSyncRemainIndependentWithOneNetworkSwitch() {
        var mobile by mutableStateOf(false)
        val actions = mutableListOf<String>()
        compose.setContent { AuraTheme {
            SettingsOverviewContent(true, mobile, false, false, false,
                { actions.add("account") }, { actions.add("sync") }, { actions.add("cloud") },
                { mobile = it; actions.add("mobile") }, { actions.add("youtube") }, { actions.add("isrc") }, { actions.add("updates") }, { actions.add("phone") })
        } }
        compose.onAllNodes(isToggleable()).assertCountEquals(1)
        compose.onNodeWithText("Données mobiles").performClick().assertIsOn()
        compose.onNodeWithContentDescription("Synchroniser maintenant").performClick()
        compose.runOnIdle { assertEquals(listOf("mobile", "sync"), actions) }
        compose.onNodeWithText("Mon compte").performClick()
        compose.onNodeWithText("Cloud AURA").performClick()
        compose.onNodeWithText("Sur ce téléphone").performClick()
        compose.onNodeWithText("Accès YouTube").performClick()
        compose.onNodeWithText("Vérifier les ISRC").performClick()
        compose.onNodeWithText("Mises à jour").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("mobile", "sync", "account", "cloud", "phone", "youtube", "isrc", "updates"), actions) }
        compose.onNodeWithText("Catalogue musical étendu").assertDoesNotExist()
        compose.onNodeWithText("Outils avancés").assertDoesNotExist()
    }
}
