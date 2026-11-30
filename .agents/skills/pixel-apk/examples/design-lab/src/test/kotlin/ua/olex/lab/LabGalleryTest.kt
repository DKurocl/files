package ua.olex.lab

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ua.olex.family.FamilyTheme
import ua.olex.family.Surfaces
import java.io.File

/** Renders the lab's pages so the layout can be reviewed without a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LabGalleryTest {
    @get:Rule val compose = createComposeRule()
    private val out = File("build/reports/lab").apply { mkdirs() }

    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent { FamilyTheme(dark = dark) { androidx.compose.material3.Surface(color = Surfaces.page, modifier = Modifier.fillMaxSize()) { Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { content() } } } }
        compose.waitForIdle()
        val b = compose.onRoot().captureToImage().asAndroidBitmap()
        out.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun verdict() = Verdict(RuntimeEnvironment.getApplication())

    @Test fun round2a() { shot("h-round2a") { TopicList(round2Topics().take(4), verdict()) } }
    @Test fun round2b() { shot("h-round2b") { TopicList(round2Topics().drop(4), verdict()) } }
    @Test fun morphGallery() { shot("i-morph") { MorphGallery(verdict()) } }
    @Test fun settingsTopicsShot() { shot("a-settings") { TopicList(settingsTopics().take(4), verdict()) } }
    @Test fun settingsTopicsDark() { shot("a-settings-dark", dark = true) { TopicList(settingsTopics().take(4), verdict()) } }
    @Test fun controls() { shot("b-controls") { TopicList(controlTopics().take(4), verdict()) } }
    @Test fun buttons() { shot("c-buttons") { TopicList(controlTopics().drop(4), verdict()) } }
    @Test fun content() { shot("d-content") { TopicList(contentTopics().take(4), verdict()) } }
    @Test fun motion() { shot("e-motion") { GlyphGallery(); HapticsLab(); TopicList(motionTopics().take(2), verdict()) } }
    @Test fun type() { shot("f-type") { TopicList(typeTopics().take(3), verdict()) } }
    @Test fun screens() { shot("g-screens") { ScreensPage(verdict()) } }
}
