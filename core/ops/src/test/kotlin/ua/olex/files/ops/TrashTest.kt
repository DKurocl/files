package ua.olex.files.ops

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ua.olex.files.fs.LocalFileSystem

class TrashTest {
    private lateinit var root: File
    private lateinit var fs: LocalFileSystem
    private var now = 1_800_000_000_000L
    private lateinit var trash: Trash

    @Before fun setUp() {
        root = Files.createTempDirectory("files-trash").toFile(); fs = LocalFileSystem(root)
        File(root, "storage").mkdirs(); File(root, "sd").mkdirs()
        trash = Trash(fs, { listOf("/storage", "/sd") }, { now })
    }
    @After fun tearDown() { root.deleteRecursively() }

    private fun write(path: String, text: String) { File(root, path.removePrefix("/")).apply { parentFile.mkdirs() }.writeText(text) }
    private fun exists(path: String) = File(root, path.removePrefix("/")).exists()

    @Test fun trashingMovesTheFileOutAndRestoreBringsItBack() {
        write("/storage/Docs/a.txt", "A")
        val item = trash.moveToTrash("/storage/Docs/a.txt")
        assertFalse(exists("/storage/Docs/a.txt"))
        assertEquals(listOf(item.id), trash.items().map { it.id })
        assertEquals("/storage/Docs/a.txt", item.originalPath); assertEquals(1L, item.size)
        val back = trash.restore(item)
        assertEquals("/storage/Docs/a.txt", back)
        assertEquals("A", File(root, "storage/Docs/a.txt").readText())
        assertTrue(trash.items().isEmpty())
    }

    @Test fun eachVolumeHasItsOwnTrashFolder() {
        write("/storage/a.txt", "A"); write("/sd/b.txt", "B")
        trash.moveToTrash("/storage/a.txt"); trash.moveToTrash("/sd/b.txt")
        assertTrue(exists("/storage/.Trash-files/index.tsv")); assertTrue(exists("/sd/.Trash-files/index.tsv"))
        assertEquals(setOf("a.txt", "b.txt"), trash.items().map { it.name }.toSet())
    }

    @Test fun foldersGoWholeAndComeBackWhole() {
        write("/storage/d/x.txt", "X"); write("/storage/d/s/y.txt", "Y")
        val item = trash.moveToTrash("/storage/d")
        assertTrue(item.isDirectory)
        trash.restore(item)
        assertEquals("Y", File(root, "storage/d/s/y.txt").readText())
    }

    @Test fun restoringWhereTheNameIsTakenNumbersIt() {
        write("/storage/a.txt", "old")
        val item = trash.moveToTrash("/storage/a.txt")
        write("/storage/a.txt", "new")
        assertEquals("/storage/a (2).txt", trash.restore(item))
        assertEquals("new", File(root, "storage/a.txt").readText()); assertEquals("old", File(root, "storage/a (2).txt").readText())
    }

    @Test fun restoringRecreatesAMissingFolder() {
        write("/storage/gone/deep/a.txt", "A")
        val item = trash.moveToTrash("/storage/gone/deep/a.txt")
        File(root, "storage/gone").deleteRecursively()
        trash.restore(item)
        assertEquals("A", File(root, "storage/gone/deep/a.txt").readText())
    }

    @Test fun namesWithTabsAndNewlinesSurviveTheIndex() {
        write("/storage/odd\tname\nhere.txt", "O")
        val item = trash.moveToTrash("/storage/odd\tname\nhere.txt")
        assertEquals("/storage/odd\tname\nhere.txt", trash.items().single().originalPath)
        trash.restore(item)
        assertTrue(exists("/storage/odd\tname\nhere.txt"))
    }

    @Test fun deleteForeverAndEmptyRemoveTheContent() {
        write("/storage/a.txt", "A"); write("/storage/b.txt", "B"); write("/sd/c.txt", "C")
        val a = trash.moveToTrash("/storage/a.txt"); trash.moveToTrash("/storage/b.txt"); trash.moveToTrash("/sd/c.txt")
        trash.deleteForever(a)
        assertEquals(2, trash.items().size)
        assertEquals(2, trash.empty())
        assertTrue(trash.items().isEmpty())
        assertTrue(File(root, "storage/.Trash-files/files").list().isNullOrEmpty())
    }

    @Test fun purgeRemovesOnlyWhatIsOlderThanThirtyDays() {
        write("/storage/old.txt", "O"); write("/storage/new.txt", "N")
        trash.moveToTrash("/storage/old.txt")
        now += 31 * 86_400_000L
        trash.moveToTrash("/storage/new.txt")
        assertEquals(1, trash.purge(30))
        assertEquals(listOf("new.txt"), trash.items().map { it.name })
    }

    @Test fun anItemWhoseFileVanishedIsDroppedFromTheList() {
        write("/storage/a.txt", "A")
        val item = trash.moveToTrash("/storage/a.txt")
        File(root, "storage/.Trash-files/files/${item.id}").delete()
        assertTrue(trash.items().isEmpty())
    }
}
