package io.github.ichir0roie.archieves

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ichir0roie.archieves.ui.ArchievesTheme
import io.github.ichir0roie.archieves.ui.StartScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class StartScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(name: String) {
        compose.setContent { ArchievesTheme { StartScreen() } }
        compose.onRoot().captureRoboImage("build/screenshots/start-$name.png")
    }

    @Test
    @Config(sdk = [36], qualifiers = "ja-w412dp-h915dp-notnight-420dpi")
    fun japanese() {
        show("ja")
        compose.onNodeWithText("Archieves local").assertIsDisplayed()
        compose.onNodeWithText("準備中").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-w412dp-h915dp-night-420dpi")
    fun englishDark() {
        show("en-dark")
        compose.onNodeWithText("Under construction").assertIsDisplayed()
    }
}
