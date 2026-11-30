package ua.olex.files

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ua.olex.family.FamilyTheme
import ua.olex.family.RevealState
import ua.olex.family.SplashHandoff
import ua.olex.family.splashReveal

/** The one activity: the home page and the folders, all drawn from the :family kit. */
class MainActivity : ComponentActivity() {
    private val services by lazy { (application as FilesApplication).services }
    private val viewModel: BrowseViewModel by viewModels {
        viewModelFactory { initializer { BrowseViewModel(services.browseFs, services.prefs, { services.volumes().map { it.path }.toSet() + services.places?.all().orEmpty().map { it.root } }) } }
    }
    

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val reveal = RevealState(start = if (savedInstanceState == null) 0f else 1f)
        SplashHandoff.install(this, reveal)
        window.decorView.postDelayed({ if (reveal.value < 1f) reveal.value = 1f }, 1500)
        setContent {
            FamilyTheme {
                Box(Modifier.splashReveal(reveal)) { FilesApp(services, viewModel) }
            }
        }
    }
}
