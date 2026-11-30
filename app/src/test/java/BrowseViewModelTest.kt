package ua.olex.files

import android.content.Context
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ua.olex.files.fs.FsError
import ua.olex.files.fs.LocalFileSystem
import ua.olex.files.model.SortKey
import ua.olex.files.model.SortOrder

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BrowseViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var root: File
    private lateinit var vm: BrowseViewModel

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        root = Files.createTempDirectory("files-vm").toFile()
        File(root, "docs").mkdirs()
        File(root, "docs/b10.txt").writeText("ten")
        File(root, "docs/b2.txt").writeText("two!")
        File(root, "docs/.hidden").writeText("h")
        File(root, "docs/sub").mkdirs()
        File(root, "top.txt").writeText("t")
        val context: Context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("files", Context.MODE_PRIVATE).edit().clear().commit()
        vm = BrowseViewModel(LocalFileSystem(root), FilesPrefs(context), { setOf("/") }, dispatcher)
    }

    @After fun tearDown() { Dispatchers.resetMain(); root.deleteRecursively() }

    private fun names() = vm.state.value.entries.map { it.name }

    @Test fun startsOnTheHomePage() = assertEquals(null, vm.state.value.path)

    @Test fun openingAFolderListsItSortedAndHidesDotFiles() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        assertEquals(listOf("sub", "b2.txt", "b10.txt"), names())
        assertFalse(vm.state.value.loading)
    }

    @Test fun showingHiddenFilesAddsThemAndIsRemembered() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        vm.setShowHidden(true)
        assertTrue(".hidden" in names())
        assertTrue(FilesPrefs(RuntimeEnvironment.getApplication()).showHidden)
    }

    @Test fun sortingByTheChosenKeyKeepsFoldersFirst() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        vm.setSort(SortOrder(SortKey.Size, descending = true))
        assertEquals(listOf("sub", "b2.txt", "b10.txt"), names())
        vm.setSort(SortOrder(SortKey.Name, descending = true))
        assertEquals(listOf("sub", "b10.txt", "b2.txt"), names())
    }

    @Test fun selectionTogglesExtendsAndInverts() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        vm.toggle("/docs/b2.txt"); vm.toggle("/docs/sub")
        assertEquals(setOf("/docs/b2.txt", "/docs/sub"), vm.state.value.selection)
        vm.toggle("/docs/sub")
        assertEquals(setOf("/docs/b2.txt"), vm.state.value.selection)
        vm.invertSelection()
        assertEquals(setOf("/docs/sub", "/docs/b10.txt"), vm.state.value.selection)
        vm.selectAll()
        assertEquals(3, vm.state.value.selection.size)
        vm.clearSelection()
        assertTrue(vm.state.value.selection.isEmpty())
    }

    @Test fun backClearsTheSelectionFirstThenGoesUpThenHome() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        vm.toggle("/docs/b2.txt")
        assertTrue(vm.up())
        assertEquals("/docs", vm.state.value.path)
        assertTrue(vm.state.value.selection.isEmpty())
        assertTrue(vm.up()); advanceUntilIdle()
        assertEquals("/", vm.state.value.path)
        assertTrue("from a volume root back goes home", vm.up())
        assertEquals(null, vm.state.value.path)
        assertFalse("nothing is left to go back to", vm.up())
    }

    @Test fun openingAFolderClearsTheSelection() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        vm.toggle("/docs/b2.txt")
        vm.open("/docs/sub")
        assertTrue(vm.state.value.selection.isEmpty())
    }

    @Test fun aMissingFolderIsAnErrorNotACrash() = runTest(dispatcher) {
        vm.open("/nope"); advanceUntilIdle()
        assertEquals(FsError.NotFound, vm.state.value.error)
        assertTrue(vm.state.value.entries.isEmpty())
        assertFalse(vm.state.value.loading)
    }

    @Test fun aSlowFolderDoesNotOverwriteTheOneOpenedAfterIt() = runTest(dispatcher) {
        vm.open("/docs"); vm.open("/docs/sub"); advanceUntilIdle()
        assertEquals("/docs/sub", vm.state.value.path)
        assertTrue(vm.state.value.entries.isEmpty())
    }

    @Test fun bookmarksTogglePersistAndAreNormalised() = runTest(dispatcher) {
        vm.toggleBookmark("/docs/")
        assertEquals(listOf("/docs"), vm.state.value.bookmarks)
        assertNotNull(FilesPrefs(RuntimeEnvironment.getApplication()).bookmarks.firstOrNull { it == "/docs" })
        vm.toggleBookmark("/docs")
        assertTrue(vm.state.value.bookmarks.isEmpty())
    }

    @Test fun copyAndCutKeepTheFilesAndClearTheSelection() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        vm.toggle("/docs/b2.txt"); vm.copySelection()
        assertEquals(Clip(listOf("/docs/b2.txt"), false), vm.state.value.clip)
        assertTrue(vm.state.value.selection.isEmpty())
        vm.toggle("/docs/b10.txt"); vm.cutSelection()
        assertEquals(Clip(listOf("/docs/b10.txt"), true), vm.state.value.clip)
        vm.clearClip()
        assertEquals(null, vm.state.value.clip)
    }

    @Test fun creatingAFolderAndAFileReloadsTheListing() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        vm.createFolder("New folder"); advanceUntilIdle()
        vm.createFile("todo.txt"); advanceUntilIdle()
        assertTrue("New folder" in names()); assertTrue("todo.txt" in names())
        assertTrue(File(root, "docs/todo.txt").exists())
    }

    @Test fun badNamesAreRefusedWithAWordAndNothingHappens() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        vm.createFolder(" "); assertEquals("The name is empty.", vm.state.value.notice); vm.dismissNotice()
        vm.createFolder("a/b"); assertEquals("A name cannot contain a slash.", vm.state.value.notice); vm.dismissNotice()
        vm.createFile(".."); assertEquals("That name is not allowed.", vm.state.value.notice)
        advanceUntilIdle()
        assertEquals(listOf("sub", "b2.txt", "b10.txt"), names())
    }

    @Test fun anExistingNameIsAnoticeNotACrashAndNeverOverwrites() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        vm.createFile("b2.txt"); advanceUntilIdle()
        assertTrue(vm.state.value.notice!!.contains("already exists"))
        assertEquals("two!", File(root, "docs/b2.txt").readText())
    }

    @Test fun renamingKeepsTheContentAndRefusesATakenName() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        vm.rename("/docs/b2.txt", "renamed.txt"); advanceUntilIdle()
        assertTrue("renamed.txt" in names()); assertFalse("b2.txt" in names())
        assertEquals("two!", File(root, "docs/renamed.txt").readText())
        vm.rename("/docs/renamed.txt", "b10.txt"); advanceUntilIdle()
        assertTrue(vm.state.value.notice!!.contains("already exists"))
        assertTrue("renamed.txt" in names())
    }

    @Test fun aBatchRenameAppliesOnlyAValidPlan() = runTest(dispatcher) {
        vm.open("/docs"); advanceUntilIdle()
        val plan = ua.olex.files.model.BatchRename.plan(listOf("b2.txt", "b10.txt"), ua.olex.files.model.RenamePattern("file {n}"))
        vm.renameBatch(plan); advanceUntilIdle()
        assertTrue("file 1.txt" in names()); assertTrue("file 2.txt" in names())
        val bad = ua.olex.files.model.BatchRename.plan(listOf("file 1.txt"), ua.olex.files.model.RenamePattern(""))
        vm.renameBatch(bad); advanceUntilIdle()
        assertTrue("file 1.txt" in names())
    }
}
