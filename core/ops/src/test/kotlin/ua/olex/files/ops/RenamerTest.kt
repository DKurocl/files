package ua.olex.files.ops

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import ua.olex.files.fs.FsException
import ua.olex.files.fs.LocalFileSystem
import ua.olex.files.model.BatchRename
import ua.olex.files.model.RenamePattern

class RenamerTest {
    private lateinit var root: File
    private lateinit var fs: LocalFileSystem
    @Before fun setUp() { root = Files.createTempDirectory("files-rename").toFile(); fs = LocalFileSystem(root) }
    @After fun tearDown() { root.deleteRecursively() }
    private fun write(name: String, text: String) = File(root, name).writeText(text)
    private fun names() = root.list()!!.sorted()

    @Test fun plainRenames() {
        write("a.txt", "A"); write("b.txt", "B")
        Renamer.apply(fs, "/", listOf("a.txt" to "x.txt", "b.txt" to "y.txt"))
        assertEquals(listOf("x.txt", "y.txt"), names()); assertEquals("A", File(root, "x.txt").readText())
    }

    @Test fun aSwapWorksWhereNaiveRenamingWouldOverwrite() {
        write("a.txt", "A"); write("b.txt", "B")
        Renamer.apply(fs, "/", listOf("a.txt" to "b.txt", "b.txt" to "a.txt"))
        assertEquals("B", File(root, "a.txt").readText()); assertEquals("A", File(root, "b.txt").readText())
        assertEquals(listOf("a.txt", "b.txt"), names())
    }

    @Test fun aChainShiftsEveryFile() {
        for (n in 1..4) write("$n.txt", "c$n")
        Renamer.apply(fs, "/", (1..4).map { "$it.txt" to "${it + 1}.txt" })
        assertEquals(listOf("2.txt", "3.txt", "4.txt", "5.txt"), names()); assertEquals("c1", File(root, "2.txt").readText()); assertEquals("c4", File(root, "5.txt").readText())
    }

    @Test fun aClashWithAnOutsideFileRollsEverythingBack() {
        write("a.txt", "A"); write("b.txt", "B"); write("taken.txt", "T")
        try { Renamer.apply(fs, "/", listOf("a.txt" to "new.txt", "b.txt" to "taken.txt")); fail("expected a clash") } catch (e: FsException) { }
        assertEquals(listOf("a.txt", "b.txt", "taken.txt"), names())
        assertEquals("A", File(root, "a.txt").readText()); assertEquals("B", File(root, "b.txt").readText()); assertEquals("T", File(root, "taken.txt").readText())
        assertTrue(root.list()!!.none { it.contains("renaming") })
    }

    @Test fun aPlannedBatchAppliesEndToEnd() {
        for (n in listOf("IMG_1.jpg", "IMG_2.jpg", "IMG_3.jpg")) write(n, n)
        val plan = BatchRename.plan(listOf("IMG_1.jpg", "IMG_2.jpg", "IMG_3.jpg"), RenamePattern("Trip {n}", pad = 2))
        assertTrue(plan.ok)
        Renamer.apply(fs, "/", plan.renames)
        assertEquals(listOf("Trip 01.jpg", "Trip 02.jpg", "Trip 03.jpg"), names())
        assertEquals("IMG_2.jpg", File(root, "Trip 02.jpg").readText())
    }
}
