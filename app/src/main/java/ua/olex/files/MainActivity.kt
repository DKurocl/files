package ua.olex.files

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import ua.olex.family.FamilyNavBar
import ua.olex.family.FamilyTheme
import ua.olex.family.NavItem
import ua.olex.family.PageScaffold
import ua.olex.family.RevealState
import ua.olex.family.RowPlace
import ua.olex.family.SplashHandoff
import ua.olex.family.SwitchRow
import ua.olex.family.splashReveal

/**
 * The scaffold starts on the owner's family look (docs/FAMILY-STYLE.md in the :family module): the
 * top bar, a bottom bar whose icons morph, rows and the Pixel switch, the splash handoff. Replace
 * the sample content; keep the parts.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val reveal = RevealState(start = if (savedInstanceState == null) 0f else 1f)
        SplashHandoff.install(this, reveal)
        window.decorView.postDelayed({ if (reveal.value < 1f) reveal.value = 1f }, 1500)
        setContent {
            FamilyTheme {
                var tab by remember { mutableIntStateOf(0) }
                var on by remember { androidx.compose.runtime.mutableStateOf(true) }
                PageScaffold(stringResource(R.string.app_name), onBack = null, modifier = androidx.compose.ui.Modifier.splashReveal(reveal),
                    bottomBar = { FamilyNavBar(listOf(NavItem("Home", "home"), NavItem("Settings", "settings")), tab, { tab = it }) }) {
                    SwitchRow(RowPlace.Alone, "Sample setting", "Replace me with the app's first real setting", on) { on = it }
                }
            }
        }
    }
}
