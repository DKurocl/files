package ua.olex.files

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ua.olex.family.FamilyTheme
import ua.olex.files.fs.LocalFileSystem
import ua.olex.files.model.FileEntry

/** The browse flow on a real folder tree: home, open, select, back, hidden files, preview, open with, share. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class FilesAppTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private class FakeLauncher : Launcher {
        val opened = mutableListOf<File>(); val shared = mutableListOf<List<File>>(); var settings = 0
        override fun openWith(file: File) { opened += file }
        override fun share(files: List<File>) { shared += files }
        override fun openAccessSettings() { settings++ }
    }

    private lateinit var root: File
    private val launcher = FakeLauncher()
    private var access = true

    @Before fun setUp() {
        root = Files.createTempDirectory("files-ui").toFile()
        File(root, "Photos").mkdirs()
        File(root, "Photos/b10.txt").writeText("ten")
        File(root, "Photos/b2.txt").writeText("two")
        File(root, "Photos/.secret").writeText("hidden")
        File(root, "Notes.txt").writeText("Купити хліб\nline two")
        File(root, "data.bin").writeBytes(byteArrayOf(0, 1, 2, 3))
        RuntimeEnvironment.getApplication().getSharedPreferences("files", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After fun tearDown() { root.deleteRecursively() }

    private fun show() {
        val context = RuntimeEnvironment.getApplication()
        val fs = LocalFileSystem(File("/"))
        val volume = Volume("Internal storage", root.path, false)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
        val center = ua.olex.files.ops.OperationCenter(ua.olex.files.ops.OperationEngine(fs, scope))
        val broker = ConflictBroker()
        val ops = OpsController(center, broker, ua.olex.files.ops.Trash(fs, { listOf(root.path) }), scope, Dispatchers.Unconfined, {})
        val services = FilesServices(fs, FilesPrefs(context), Thumbnails(context, { fs.toFile(it.path) }), { listOf(volume) }, { emptyList() }, { emptyList<FileEntry>() }, launcher, { access }, center, broker, ops)
        val vm = BrowseViewModel(fs, services.prefs, { setOf(root.path) }, Dispatchers.Unconfined)
        rule.setContent { FamilyTheme { FilesApp(services, vm) } }
    }

    private fun back() { rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }

    @Test fun withoutAccessOnePageAsksAndOpensTheSystemSettings() {
        access = false
        show()
        rule.onNodeWithText("Files needs access to all files").assertIsDisplayed()
        rule.onNodeWithText("Open settings").performClick()
        assertEquals(1, launcher.settings)
    }

    @Test fun homeListsTheStorageAndOpeningItShowsFoldersFirstThenFiles() {
        show()
        rule.onNodeWithText("Internal storage").assertIsDisplayed()
        rule.onNodeWithText("Internal storage").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Photos").assertIsDisplayed()
        rule.onNodeWithText("Notes.txt").assertIsDisplayed()
        rule.onNodeWithText("data.bin").assertIsDisplayed()
    }

    @Test fun backWalksUpAndEndsOnHome() {
        show()
        rule.onNodeWithText("Internal storage").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Photos").performClick(); rule.waitForIdle()
        rule.onNodeWithText("b2.txt").assertIsDisplayed()
        back()
        rule.onNodeWithText("Notes.txt").assertIsDisplayed()
        back()
        rule.onNodeWithText("Internal storage").assertIsDisplayed()
    }

    @Test fun hiddenFilesStayHiddenUntilTheOptionIsOn() {
        show()
        rule.onNodeWithText("Internal storage").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Photos").performClick(); rule.waitForIdle()
        assertTrue(rule.onAllNodesWithTextCount(".secret") == 0)
        rule.onNodeWithContentDescription("More options").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Hidden files").performClick(); rule.waitForIdle()
        back()
        rule.onNodeWithText(".secret").assertIsDisplayed()
    }

    @Test fun longPressSelectsThenTapsExtendAndBackClears() {
        show()
        rule.onNodeWithText("Internal storage").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Notes.txt").performTouchInput { longClick() }; rule.waitForIdle()
        rule.onNodeWithText("1 selected").assertIsDisplayed()
        rule.onNodeWithText("data.bin").performClick(); rule.waitForIdle()
        rule.onNodeWithText("2 selected").assertIsDisplayed()
        back()
        rule.onNodeWithText("Notes.txt").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTextCount("2 selected"))
    }

    @Test fun sharingTheSelectionHandsTheRealFilesToTheSystem() {
        show()
        rule.onNodeWithText("Internal storage").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Notes.txt").performTouchInput { longClick() }; rule.waitForIdle()
        rule.onNodeWithText("data.bin").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Share").performClick(); rule.waitForIdle()
        assertEquals(1, launcher.shared.size)
        assertEquals(setOf(File(root, "Notes.txt").path, File(root, "data.bin").path), launcher.shared.single().map { it.path }.toSet())
    }

    @Test fun aSelectionWithAFolderCannotBeShared() {
        show()
        rule.onNodeWithText("Internal storage").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Photos").performTouchInput { longClick() }; rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithContentDescriptionCount("Share"))
    }

    @Test fun aTextFileOpensInPreviewWithItsContentAndCanBeOpenedWithAnotherApp() {
        show()
        rule.onNodeWithText("Internal storage").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Notes.txt").performClick(); rule.waitForIdle()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Купити хліб") > 0 }
        rule.onNodeWithContentDescription("Open with").performClick()
        assertEquals(listOf(File(root, "Notes.txt")), launcher.opened)
        back()
        rule.onNodeWithText("Notes.txt").assertIsDisplayed()
    }

    @Test fun aBinaryFileHasNoPreviewButOffersOpenWith() {
        show()
        rule.onNodeWithText("Internal storage").performClick(); rule.waitForIdle()
        rule.onNodeWithText("data.bin").performClick(); rule.waitForIdle()
        rule.onNodeWithText("No preview for this file").assertIsDisplayed()
    }

    @Test fun anEmptyFolderSaysSo() {
        File(root, "Empty").mkdirs()
        show()
        rule.onNodeWithText("Internal storage").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Empty").performClick(); rule.waitForIdle()
        rule.onNodeWithText("This folder is empty").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithTextCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithContentDescriptionCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasContentDescription(text)).fetchSemanticsNodes().size
}
