package ua.olex.files

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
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
        val opened = mutableListOf<File>(); val shared = mutableListOf<List<File>>(); var settings = 0; var shizukuOpened = 0; val urls = mutableListOf<String>()
        override fun openShizuku() { shizukuOpened++ }
        override fun openUrl(url: String) { urls += url }
        override fun openWith(file: File) { opened += file }
        override fun share(files: List<File>) { shared += files }
        override fun openAccessSettings() { settings++ }
    }

    private lateinit var root: File
    private val launcher = FakeLauncher()
    private var access = true

    @Before fun setUp() {
        connectPlace = { null }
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

    private var shizuku: ua.olex.files.fs.shizuku.FixedShizuku? = null
    private var connectPlace: (String) -> ua.olex.files.fs.FileSystem? = { null }
    private lateinit var placeStore: ua.olex.files.network.PlaceStore

    private fun show() {
        val context = RuntimeEnvironment.getApplication()
        val fs = LocalFileSystem(File("/"))
        val isAppData = { p: String -> p.startsWith(File(root, "Android/data").path) }
        val gateway = shizuku ?: ua.olex.files.fs.shizuku.FixedShizuku()
        val routed = ua.olex.files.fs.RoutingFileSystem(fs, ua.olex.files.fs.shizuku.ShizukuFileSystem({ gateway.service }), isAppData)
        val placePrefs = context.getSharedPreferences("places-ui", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        if (!::placeStore.isInitialized) placeStore = ua.olex.files.network.PlaceStore(placePrefs, ua.olex.files.network.CredentialVault(placePrefs, { key }))
        val browse = ua.olex.files.network.NetworkMountFileSystem(routed, { connectPlace(it) })
        val volume = Volume("Internal storage", root.path, false)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
        val center = ua.olex.files.ops.OperationCenter(ua.olex.files.ops.OperationEngine(fs, scope))
        val broker = ConflictBroker()
        val ops = OpsController(center, broker, ua.olex.files.ops.Trash(fs, { listOf(root.path) }), scope, Dispatchers.Unconfined, {})
        val services = FilesServices(fs, FilesPrefs(context), Thumbnails(context, { fs.toFile(it.path) }), { listOf(volume) }, { emptyList() }, { emptyList<FileEntry>() }, launcher, { access }, center, broker, ops,
            browseFs = browse, shizuku = gateway, isAppDataPath = isAppData, places = placeStore, mounts = browse)
        val vm = BrowseViewModel(browse, services.prefs, { setOf(root.path) + placeStore.all().map { it.root } }, Dispatchers.Unconfined)
        rule.setContent { androidx.compose.runtime.CompositionLocalProvider(ua.olex.family.LocalInline provides true) { FamilyTheme { FilesApp(services, vm) } } }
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
        openStorage()
        rule.onNodeWithText("Photos").performClick(); rule.waitForIdle()
        rule.onNodeWithText("b2.txt").assertIsDisplayed()
        back()
        rule.onNodeWithText("Notes.txt").assertIsDisplayed()
        back()
        rule.onNodeWithText("Internal storage").assertIsDisplayed()
    }

    @Test fun hiddenFilesStayHiddenUntilTheOptionIsOn() {
        show()
        openStorage()
        rule.onNodeWithText("Photos").performClick(); rule.waitForIdle()
        assertTrue(rule.onAllNodesWithTextCount(".secret") == 0)
        rule.onNodeWithContentDescription("More options").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Hidden files").performClick(); rule.waitForIdle()
        back()
        rule.onNodeWithText(".secret").assertIsDisplayed()
    }

    @Test fun longPressSelectsThenTapsExtendAndBackClears() {
        show()
        openStorage()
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
        openStorage()
        rule.onNodeWithText("Notes.txt").performTouchInput { longClick() }; rule.waitForIdle()
        rule.onNodeWithText("data.bin").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Share").performClick(); rule.waitForIdle()
        assertEquals(1, launcher.shared.size)
        assertEquals(setOf(File(root, "Notes.txt").path, File(root, "data.bin").path), launcher.shared.single().map { it.path }.toSet())
    }

    @Test fun aSelectionWithAFolderCannotBeShared() {
        show()
        openStorage()
        rule.onNodeWithText("Photos").performTouchInput { longClick() }; rule.waitForIdle()
        rule.onNodeWithText("Share").assertIsNotEnabled()
    }

    @Test fun aTextFileOpensInPreviewWithItsContentAndCanBeOpenedWithAnotherApp() {
        show()
        openStorage()
        rule.onNodeWithText("Notes.txt").performClick(); rule.waitForIdle()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Купити хліб") > 0 }
        rule.onNodeWithContentDescription("Open with").performClick()
        assertEquals(listOf(File(root, "Notes.txt")), launcher.opened)
        back()
        rule.onNodeWithText("Notes.txt").assertIsDisplayed()
    }

    @Test fun aBinaryFileHasNoPreviewButOffersOpenWith() {
        show()
        openStorage()
        rule.onNodeWithText("data.bin").performClick(); rule.waitForIdle()
        rule.onNodeWithText("No preview for this file").assertIsDisplayed()
    }

    @Test fun anEmptyFolderSaysSo() {
        File(root, "Empty").mkdirs()
        show()
        openStorage()
        rule.onNodeWithText("Empty").performClick(); rule.waitForIdle()
        rule.onNodeWithText("This folder is empty").assertIsDisplayed()
    }


    private fun openStorage() {
        rule.waitUntil(10_000) { rule.onAllNodesWithTextCount("Internal storage") > 0 }
        rule.onNodeWithText("Internal storage").performClick(); rule.waitForIdle()
    }
    private fun select(vararg names: String) {
        rule.onNodeWithText(names.first()).performTouchInput { longClick() }; rule.waitForIdle()
        for (n in names.drop(1)) { rule.onNodeWithText(n).performClick(); rule.waitForIdle() }
    }
    private fun waitFor(what: String, check: () -> Boolean) { rule.waitUntil(10_000) { rule.waitForIdle(); check() }; assertTrue(what, check()) }

    @Test fun copyThenPasteIntoAnotherFolderLeavesBothCopies() {
        show(); openStorage()
        select("Notes.txt")
        rule.onNodeWithText("Copy").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Photos").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Paste here").performClick()
        waitFor("pasted") { File(root, "Photos/Notes.txt").exists() }
        assertTrue(File(root, "Notes.txt").exists())
        assertEquals("Купити хліб\nline two", File(root, "Photos/Notes.txt").readText())
    }

    @Test fun cutThenPasteMovesTheFile() {
        show(); openStorage()
        select("data.bin")
        rule.onNodeWithText("Move").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Photos").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Paste here").performClick()
        waitFor("moved") { File(root, "Photos/data.bin").exists() }
        assertFalse(File(root, "data.bin").exists())
    }

    @Test fun aTakenNameAsksAndKeepBothNumbersTheNewOne() {
        File(root, "Photos/Notes.txt").writeText("old")
        show(); openStorage()
        select("Notes.txt")
        rule.onNodeWithText("Copy").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Photos").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Paste here").performClick()
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("Keep both") > 0 }
        rule.onNodeWithText("Keep both").performClick()
        waitFor("kept both") { File(root, "Photos/Notes (2).txt").exists() }
        assertEquals("old", File(root, "Photos/Notes.txt").readText())
    }

    @Test fun replaceOverwritesTheExistingFile() {
        File(root, "Photos/Notes.txt").writeText("old")
        show(); openStorage()
        select("Notes.txt")
        rule.onNodeWithText("Copy").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Photos").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Paste here").performClick()
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("Replace") > 0 }
        rule.onNodeWithText("Replace").performClick()
        waitFor("replaced") { File(root, "Photos/Notes.txt").readText().startsWith("Купити") }
    }

    @Test fun trashingRemovesTheFileAndTheTrashPageCanRestoreIt() {
        show(); openStorage()
        select("data.bin")
        rule.onNodeWithText("Trash").performClick()
        waitFor("trashed") { !File(root, "data.bin").exists() }
        rule.waitUntil(5_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("Moved 1 item to the trash.") > 0 }
        back()
        rule.onNodeWithText("Trash").performClick(); rule.waitForIdle()
        rule.waitUntil(5_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("data.bin") > 0 }
        rule.onNodeWithText("data.bin").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Restore").performClick()
        waitFor("restored") { File(root, "data.bin").exists() }
    }

    @Test fun newFolderAppearsInTheListing() {
        show(); openStorage()
        rule.onNodeWithContentDescription("New").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Name").performTextInput("Receipts")
        rule.onNodeWithText("Create").performClick(); rule.waitForIdle()
        waitFor("created") { File(root, "Receipts").isDirectory }
        rule.onNodeWithText("Receipts").assertIsDisplayed()
    }

    @Test fun renamingASingleItemKeepsItInTheSameFolder() {
        show(); openStorage()
        select("Notes.txt")
        rule.onNodeWithText("More").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Rename").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Name").performTextReplacement("Ideas.txt")
        rule.onNode(hasText("Rename") and hasClickAction()).performClick()
        waitFor("renamed") { File(root, "Ideas.txt").exists() }
        assertFalse(File(root, "Notes.txt").exists())
    }

    @Test fun deleteForeverAsksFirstThenRemovesTheFile() {
        show(); openStorage()
        select("data.bin")
        rule.onNodeWithText("More").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Delete forever").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Delete forever?").assertIsDisplayed()
        assertTrue(File(root, "data.bin").exists())
        rule.onNodeWithText("Delete").performClick()
        waitFor("deleted") { !File(root, "data.bin").exists() }
    }

    @Test fun severalItemsCanBeRenamedWithAPatternAfterAPreview() {
        show(); openStorage()
        rule.onNodeWithText("Photos").performClick(); rule.waitForIdle()
        select("b10.txt", "b2.txt")
        rule.onNodeWithText("More").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Rename with a pattern").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Pattern").performTextReplacement("Pic {n}")
        rule.onNodeWithText("Pic 1.txt").assertIsDisplayed()
        rule.onNodeWithContentDescription("Rename").performClick()
        waitFor("renamed") { File(root, "Photos/Pic 1.txt").exists() && File(root, "Photos/Pic 2.txt").exists() }
    }

    @Test fun propertiesShowTheSizeAndCanCalculateAChecksum() {
        show(); openStorage()
        select("data.bin")
        rule.onNodeWithText("More").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Properties").performClick(); rule.waitForIdle()
        rule.onNodeWithText("SHA-256").performClick()
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("054edec1d0211f624fed0cbca9d4f9400b0e491c43742af2c5b0abebf0c990d8") > 0 }
    }

    private fun fixture(name: String) = java.io.File("../testdata/archives/$name").canonicalFile.also { it.copyTo(File(root, name), overwrite = true) }

    @Test fun tappingAnArchiveLooksInsideAndExtractAllMakesTheExactTree() {
        fixture("plain.zip")
        show(); openStorage()
        rule.onNodeWithText("plain.zip").performClick()
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("readme.txt") > 0 }
        rule.onNodeWithText("docs").assertIsDisplayed()
        rule.onNodeWithText("docs").performClick(); rule.waitForIdle()
        rule.onNodeWithText("note.txt").assertIsDisplayed()
        back()
        rule.onNodeWithContentDescription("Extract all").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Extract").performClick()
        waitFor("extracted") { File(root, "plain/data/random.bin").exists() && File(root, "plain/docs/note.txt").exists() }
        assertEquals(70000L, File(root, "plain/data/random.bin").length())
        assertTrue(File(root, "plain/docs/empty folder").isDirectory)
    }

    @Test fun anArchiveWithAPasswordAsksAndAWrongOneIsRefused() {
        fixture("aes.zip")
        show(); openStorage()
        rule.onNodeWithText("aes.zip").performClick(); rule.waitForIdle()
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("Password") > 0 }
        rule.onNode(hasSetTextAction()).performTextInput("nope")
        rule.onNodeWithText("Open").performClick()
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("That password is wrong.") > 0 }
        rule.onNode(hasSetTextAction()).performTextReplacement("p\u00e4ss w\u00f6rd \u0434")
        rule.onNodeWithText("Open").performClick()
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("readme.txt") > 0 }
    }

    @Test fun compressingTheSelectionMakesAnArchiveThatOpens() {
        show(); openStorage()
        select("Notes.txt", "data.bin")
        rule.onNodeWithText("More").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Compress").performClick(); rule.waitForIdle()
        rule.onNodeWithText("7z").performClick()
        rule.onNode(hasContentDescription("Create") and hasClickAction()).performClick()
        waitFor("archive made") { root.listFiles { f -> f.name.endsWith(".7z") }!!.isNotEmpty() }
        val made = root.listFiles { f -> f.name.endsWith(".7z") }!!.single()
        ua.olex.files.archive.Archives.open(made).use { r -> assertEquals(setOf("Notes.txt", "data.bin"), r.entries.map { it.path }.toSet()) }
    }

    @Test @Config(sdk = [35], qualifiers = "w900dp-h700dp-xhdpi") fun onAWideScreenTheFolderAndThePreviewSitSideBySide() {
        show(); openStorage()
        rule.onNodeWithText("Pick a file").assertIsDisplayed()
        rule.onNodeWithText("Notes.txt").performClick(); rule.waitForIdle()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Купити хліб", substring = true) > 0 }
        rule.onNodeWithText("data.bin").assertIsDisplayed()
    }

    @Test fun archiveNamesAreRecognisedAndPlainFilesAreNot() {
        assertTrue(looksLikeArchive("a.ZIP")); assertTrue(looksLikeArchive("b.tar.gz")); assertTrue(looksLikeArchive("c.7z")); assertTrue(looksLikeArchive("d.rar"))
        assertFalse(looksLikeArchive("notes.txt")); assertFalse(looksLikeArchive("app.apk"))
        assertEquals("Photos", archiveStem("Photos.tar.gz")); assertEquals("a.b", archiveStem("a.b.zip")); assertEquals("x", archiveStem("x"))
    }

    private fun appDataFolder(): File = File(root, "Android/data/com.example.app").also { it.mkdirs(); File(it, "save.dat").writeText("game") }

    @Test fun androidDataWithoutShizukuShowsOneRowThatSaysWhatToDo() {
        appDataFolder()
        for ((state, title) in listOf(ua.olex.files.fs.shizuku.ShizukuState.Missing to "Shizuku is needed for this folder", ua.olex.files.fs.shizuku.ShizukuState.NotRunning to "Shizuku is not running")) {
            shizuku = ua.olex.files.fs.shizuku.FixedShizuku(state)
            show(); openStorage()
            rule.onNodeWithText("Android").performClick(); rule.waitForIdle()
            rule.onNodeWithText("data").performClick(); rule.waitForIdle()
            rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount(title) > 0 }
            rule.onNodeWithText(title).performClick()
            if (state == ua.olex.files.fs.shizuku.ShizukuState.Missing) assertEquals(listOf("https://shizuku.rikka.app/download/"), launcher.urls) else assertEquals(1, launcher.shizukuOpened)
            rule.activityRule.scenario.recreate()
        }
    }

    @Test fun whenShizukuBecomesReadyTheFolderOpensWithoutLeavingThePage() {
        appDataFolder()
        val service = ua.olex.files.fs.shizuku.FileUserService(LocalFileSystem(File("/")))
        shizuku = ua.olex.files.fs.shizuku.FixedShizuku(ua.olex.files.fs.shizuku.ShizukuState.NeedsPermission)
        show(); openStorage()
        rule.onNodeWithText("Android").performClick(); rule.waitForIdle()
        rule.onNodeWithText("data").performClick(); rule.waitForIdle()
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("Allow Files in Shizuku") > 0 }
        rule.onNodeWithText("Allow Files in Shizuku").performClick()
        assertEquals(1, shizuku!!.permissionRequests)
        shizuku!!.service = service
        shizuku!!.set(ua.olex.files.fs.shizuku.ShizukuState.Ready)
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("com.example.app") > 0 }
        rule.onNodeWithText("com.example.app").performClick(); rule.waitForIdle()
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("save.dat") > 0 }
    }

    @Test fun addingAPlaceSavesItWithAnEncryptedPasswordAndShowsItOnHome() {
        show()
        rule.waitUntil(10_000) { rule.onAllNodesWithTextCount("Add place") > 0 }
        rule.onNodeWithText("Add place").performClick(); rule.waitForIdle()
        rule.onNodeWithText("SFTP").performClick(); rule.waitForIdle()
        rule.onNode(hasText("Name") and hasSetTextAction()).performTextInput("Work server")
        rule.onNode(hasText("Server") and hasSetTextAction()).performTextInput("work.example")
        rule.onNode(hasText("Username") and hasSetTextAction()).performTextInput("olex")
        rule.onNode(hasText("Password") and hasSetTextAction()).performTextInput("hunter2")
        rule.onNode(hasContentDescription("Save") and hasClickAction()).performClick(); rule.waitForIdle()
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("Work server") > 0 }
        val saved = placeStore.all().single()
        assertEquals("work.example", saved.host); assertEquals(22, saved.port); assertEquals(ua.olex.files.network.Protocol.Sftp, saved.protocol)
        assertEquals("hunter2", placeStore.password(saved.id))
    }

    @Test fun aPlaceThatCannotBeReachedSaysSoWhenTested() {
        show()
        rule.waitUntil(10_000) { rule.onAllNodesWithTextCount("Add place") > 0 }
        rule.onNodeWithText("Add place").performClick(); rule.waitForIdle()
        rule.onNodeWithText("SFTP").performClick(); rule.waitForIdle()
        rule.onNode(hasText("Server") and hasSetTextAction()).performTextInput("127.0.0.1")
        rule.onNode(hasText("Port") and hasSetTextAction()).performTextInput("1")
        rule.onNode(hasText("Test connection") and hasClickAction()).performClick()
        rule.waitUntil(20_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("Could not connect", substring = true) > 0 }
    }

    @Test fun openingASavedPlaceBrowsesItsFolders() {
        val remote = Files.createTempDirectory("remote-place").toFile()
        File(remote, "Movies").mkdirs(); File(remote, "report.pdf").writeText("pdf")
        placeStore = run {
            val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("places-ui-pre", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
            val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            ua.olex.files.network.PlaceStore(prefs, ua.olex.files.network.CredentialVault(prefs, { key })).also { it.save(ua.olex.files.network.Place("nas", "Home NAS", ua.olex.files.network.Protocol.Smb, "nas.local", 445, "media", "olex"), "pw") }
        }
        connectPlace = { id -> if (id == "nas") LocalFileSystem(remote, "fake-nas") else null }
        show()
        rule.waitUntil(10_000) { rule.onAllNodesWithTextCount("Home NAS") > 0 }
        rule.onNodeWithText("Home NAS").performClick(); rule.waitForIdle()
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.onAllNodesWithTextCount("Movies") > 0 }
        rule.onNodeWithText("report.pdf").assertIsDisplayed()
        back()
        rule.onNodeWithText("Home NAS").assertIsDisplayed()
        remote.deleteRecursively()
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithTextCount(text: String, substring: Boolean = false) =
        onAllNodes(androidx.compose.ui.test.hasText(text, substring = substring)).fetchSemanticsNodes().size
    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithContentDescriptionCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasContentDescription(text)).fetchSemanticsNodes().size
}
