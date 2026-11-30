package ua.olex.files.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val APP = "ua.olex.files"

/** Finds and clicks again when the node went stale: pages animate while they change. */
private fun UiDevice.clickWhenStable(selector: BySelector, attempts: Int = 5) {
    repeat(attempts) {
        waitForIdle()
        val node = checkNotNull(wait(Until.findObject(selector), 8_000)) { "Not found: $selector" }
        try { node.click(); return } catch (_: StaleObjectException) { }
    }
    error("Could not click $selector after $attempts attempts")
}

/** The bottom navigation tab with this name: the lowest object carrying the text, since the page title can say the same word. */
private fun UiDevice.tab(name: String) {
    repeat(5) {
        waitForIdle()
        val node = findObjects(By.text(name)).maxByOrNull { it.visibleBounds.top }
        if (node != null) { try { node.click(); return } catch (_: StaleObjectException) { } }
    }
    error("No tab $name")
}

/** What is on screen, for a failure message: the texts and descriptions of everything that has one. */
private fun UiDevice.onScreen(): String = findObjects(By.pkg(APP)).mapNotNull { it.text ?: it.contentDescription }.distinct().joinToString(" | ")

@RunWith(AndroidJUnit4::class)
class FilesProfile {
    @get:Rule val profile = BaselineProfileRule()

    /** Files shows nothing until "All files access" is allowed; the throwaway test device allows it from the shell. */
    @Before fun allowAccess() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("appops set $APP MANAGE_EXTERNAL_STORAGE allow").close()
        Thread.sleep(500)
    }

    private fun MacrobenchmarkScope.homeShown() = check(device.wait(Until.hasObject(By.text("Add place")), 15_000)) { "Home did not appear" }

    @Test fun startup() {
        profile.collect(packageName = APP, includeInStartupProfile = true) {
            pressHome()
            startActivityAndWait()
            homeShown()
        }
    }

    @Test fun journeys() {
        profile.collect(packageName = APP, includeInStartupProfile = false) {
            pressHome()
            startActivityAndWait()
            homeShown()
            // Browse: into the first storage (the row that says how much is free), a folder if there is one, and back out.
            device.clickWhenStable(By.textContains("free of"))
            check(device.wait(Until.hasObject(By.desc("Back")), 8_000)) { "The storage did not open" }
            if (device.hasObject(By.text("Download"))) { device.clickWhenStable(By.text("Download")); device.waitForIdle(); device.pressBack(); device.waitForIdle() }
            device.pressBack()
            homeShown()
            // Search, Storage (the scan can take a while on a big phone), Apps, and home again.
            device.tab("Search"); check(device.wait(Until.hasObject(By.textContains("Search files and folders")), 8_000)) { "Search did not open. On screen: ${device.onScreen()}" }
            device.pressBack(); device.waitForIdle() // closes the keyboard of the Search page, or leaves the page; taps on the bar are lost while it is up
            if (!device.hasObject(By.text("Add place"))) device.tab("Browse")
            homeShown()
            device.tab("Storage"); check(device.wait(Until.hasObject(By.desc("Scan again")), 60_000)) { "Storage did not finish. On screen: ${device.onScreen()}" }
            device.tab("Browse"); homeShown()
            device.tab("Apps"); check(device.wait(Until.hasObject(By.text("Filter by name")), 20_000)) { "Apps did not load. On screen: ${device.onScreen()}" }
            device.tab("Browse")
            homeShown()
        }
    }
}
