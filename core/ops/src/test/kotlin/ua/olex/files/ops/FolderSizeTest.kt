package ua.olex.files.ops

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test
import ua.olex.files.fs.LocalFileSystem

class FolderSizeTest {
    private val root = Files.createTempDirectory("size").toFile()
    private val fs = LocalFileSystem(root)
    private fun put(rel: String, bytes: Int) = File(root, rel).also { it.parentFile.mkdirs(); it.writeBytes(ByteArray(bytes)) }

    @Test fun `totals count bytes, files and folders below`() {
        put("a/one.bin", 100); put("a/b/two.bin", 250); put("a/b/c/three.bin", 1); File(root, "a/empty").mkdirs()
        assertEquals(FolderTotals(351, 3, 3), FolderSize.of(fs, "/a"))
    }

    @Test fun `a file is its own size`() {
        put("x.bin", 42)
        assertEquals(FolderTotals(42, 1, 0), FolderSize.of(fs, "/x.bin"))
    }

    @Test fun `a missing path is empty`() {
        assertEquals(FolderTotals(0, 0, 0), FolderSize.of(fs, "/nope"))
    }

    @Test fun `the checkpoint can stop the walk`() {
        put("a/one.bin", 1)
        var calls = 0
        val failure = runCatching { FolderSize.of(fs, "/a") { calls++; throw IllegalStateException("stop") } }
        assertEquals(1, calls); assertEquals("stop", failure.exceptionOrNull()?.message)
    }
}
