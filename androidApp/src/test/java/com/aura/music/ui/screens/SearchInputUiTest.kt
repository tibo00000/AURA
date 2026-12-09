package com.aura.music.ui.screens

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.aura.music.ui.theme.AuraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class SearchInputUiTest {
    @get:Rule val compose = createComposeRule()
    private var submissions = 0
    private var hides = 0
    private val keyboard = object : SoftwareKeyboardController {
        override fun show() = Unit
        override fun hide() { hides++ }
    }

    private fun input() = compose.onNode(hasSetTextAction())
    private fun showInput() {
        compose.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                AuraTheme {
                    SearchBarInput("Damso", {}, { submissions++ }, {})
                }
            }
        }
        input().performClick()
        input().assertIsFocused()
    }

    @Test fun imeSearchDismissesKeyboardAndFocusBeforeSubmittingOnce() {
        showInput()
        input().performImeAction()
        input().assertIsNotFocused()
        compose.runOnIdle { assertEquals(1, submissions); assertEquals(1, hides) }
    }

    @Test fun hardwareEnterAndNumpadEnterSubmitOnceAndDismissKeyboard() {
        showInput()
        for ((index, key) in listOf(Key.Enter, Key.NumPadEnter).withIndex()) {
            input().performClick()
            input().performKeyInput { keyDown(key) }
            input().assertIsFocused()
            compose.runOnIdle { assertEquals(index, submissions); assertEquals(index, hides) }
            input().performKeyInput { keyUp(key) }
            input().assertIsNotFocused()
        }
        compose.runOnIdle { assertEquals(2, submissions); assertEquals(2, hides) }
    }

    @Test fun typingKeepsFocusAndDoesNotSubmit() {
        showInput()
        input().performTextInput("a")
        input().assertIsFocused()
        compose.runOnIdle { assertEquals(0, submissions); assertEquals(0, hides) }
    }
}
