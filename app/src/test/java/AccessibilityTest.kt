package ua.olex.files

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ua.olex.family.FamilyTheme
import ua.olex.family.Surfaces

/** Every tappable thing on every screen is at least 48 dp each way and has a name TalkBack can read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @Test fun everyTappableThingIsBigEnoughAndHasAName() {
        var index by mutableIntStateOf(0)
        compose.setContent { androidx.compose.runtime.CompositionLocalProvider(ua.olex.family.LocalInline provides true) { FamilyTheme { Surface(Modifier.fillMaxSize(), color = Surfaces.page) { Screens.all[index].second() } } } }
        val problems = mutableListOf<String>()
        for (i in Screens.all.indices) {
            compose.runOnIdle { index = i }
            compose.waitForIdle()
            for (node in compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()) {
                val w = node.touchBoundsInRoot.width / 2f; val h = node.touchBoundsInRoot.height / 2f
                if (node.boundsInRoot.isEmpty) continue // scrolled out or clipped: not on screen, nothing to tap
                val enabled = node.config.getOrNull(SemanticsProperties.Disabled) == null
                val named = node.config.getOrNull(SemanticsProperties.Text)?.isNotEmpty() == true || node.config.getOrNull(SemanticsProperties.ContentDescription)?.isNotEmpty() == true
                if (enabled && (w < 48f || h < 48f)) problems += "${Screens.all[i].first}: tappable ${w}x$h dp"
                if (!named) problems += "${Screens.all[i].first}: tappable without a name"
            }
        }
        assertTrue("Accessibility problems:\n" + problems.distinct().joinToString("\n"), problems.isEmpty())
    }
}
