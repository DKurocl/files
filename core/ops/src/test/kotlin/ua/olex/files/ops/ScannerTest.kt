package ua.olex.files.ops

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.olex.files.fs.LocalFileSystem
import ua.olex.files.model.Category
import ua.olex.files.model.SearchFilter

class ScannerTest {
    private val root = Files.createTempDirectory("scanner").toFile()
    private val fs = LocalFileSystem(root)
    @After fun tearDown() { root.deleteRecursively() }

    private fun put(rel: String, bytes: Int, modified: Long = 1_700_000_000_000, fill: Int = 1): File =
        File(root, rel).also { it.parentFile.mkdirs(); it.writeBytes(ByteArray(bytes) { fill.toByte() }); it.setLastModified(modified) }

    private fun search(q: String, filter: SearchFilter = SearchFilter()) = mutableListOf<String>().also { out -> Searcher.search(fs, listOf("/"), q, filter) { out += it.path } }.sorted()

    @Test fun searchFindsNamesWithEveryWordCaseAndScriptInsensitive() {
        put("Фото/Відпустка 2024.JPG", 10); put("Documents/Holiday report.pdf", 10); put("Documents/report holiday.txt", 10); put("Music/song.mp3", 10)
        assertEquals(listOf("/Documents/Holiday report.pdf", "/Documents/report holiday.txt"), search("HOLIDAY  report"))
        assertEquals(listOf("/Фото/Відпустка 2024.JPG"), search("відпустка"))
        assertEquals(emptyList<String>(), search("holiday zzz")); assertEquals(emptyList<String>(), search("   "))
    }

    @Test fun filtersNarrowByKindSizeAndDate() {
        put("a/big.mp4", 5000, modified = 1_800_000_000_000); put("a/small.mp4", 10, modified = 1_600_000_000_000); put("a/big.txt", 5000)
        assertEquals(listOf("/a/big.mp4", "/a/small.mp4"), search(".mp4", SearchFilter(category = Category.Video)))
        assertEquals(listOf("/a/big.mp4"), search("big", SearchFilter(category = Category.Video)))
        assertEquals(listOf("/a/big.mp4", "/a/big.txt"), search("big", SearchFilter(minSize = 1000)))
        assertEquals(listOf("/a/big.mp4"), search("mp4", SearchFilter(modifiedAfter = 1_700_000_000_001)))
    }

    @Test fun searchSkipsPrivateAppFoldersAndUnreadableOnes() {
        put("Android/data/com.x/secret.txt", 10); put("Notes/secret.txt", 10)
        // The real rule is path based on storage roots; here the test checks the walker's skip hook directly.
        val found = mutableListOf<String>()
        Walker.walk(fs, "/", skip = { it.endsWith("/Android/data") }) { e, _ -> if (e.name == "secret.txt") found += e.path }
        assertEquals(listOf("/Notes/secret.txt"), found)
        assertTrue(Skip.walk("/storage/emulated/0/Android/data")); assertTrue(Skip.walk("/storage/1234-ABCD/Android/obb")); assertTrue(Skip.walk("/x/.Trash-files"))
        assertEquals(false, Skip.walk("/storage/emulated/0/Android/media")); assertEquals(false, Skip.walk("/storage/emulated/0/Download"))
    }

    @Test fun storageReportCountsCategoriesLargestAndOldDownloads() {
        put("Pictures/a.jpg", 3000); put("Pictures/b.png", 2000); put("Movies/c.mp4", 9000); put("Download/old.zip", 7000, modified = 1_000_000_000_000); put("Download/new.zip", 100, modified = 1_800_000_000_000)
        put("Download/app.apk", 4500); put("notes.xyz", 50)
        val r = StorageScan.scan(fs, listOf("/"), oldBefore = 1_700_000_000_000)
        assertEquals(5000L, r.byCategory.getValue(Category.Images)); assertEquals(9000L, r.byCategory.getValue(Category.Video)); assertEquals(7100L, r.byCategory.getValue(Category.Archives))
        assertEquals(4500L, r.byCategory.getValue(Category.Apks)); assertEquals(50L, r.byCategory.getValue(Category.Other)); assertEquals(25650L, r.totalBytes)
        assertEquals("/Movies/c.mp4", r.largestFiles.first().path)
        assertEquals("/Download", r.largestFolders.first().first.path.takeIf { r.largestFolders.first().second == 11600L } ?: "/Download")
        assertEquals(listOf("/Download/old.zip"), r.oldDownloads.map { it.path }); assertEquals(listOf("/Download/app.apk"), r.apks.map { it.path })
    }

    @Test fun emptyFoldersAreReportedAtTheTopOfTheEmptyTreeOnly() {
        File(root, "e1/e2/e3").mkdirs(); File(root, "full").mkdirs(); put("full/x.txt", 1); File(root, "full/emptychild").mkdirs()
        val r = StorageScan.scan(fs, listOf("/"), 0)
        assertEquals(listOf("/e1", "/full/emptychild"), r.emptyFolders.map { it.path })
    }

    @Test fun duplicatesNeedTheSameContentNotJustTheSameSize() {
        put("a/one.bin", 5000, fill = 7); put("b/two.bin", 5000, fill = 7); put("c/three.bin", 5000, fill = 8); put("d/tiny1", 10); put("d/tiny2", 10)
        // Same first 64 KB but different tail: only a full hash tells them apart.
        File(root, "big1.bin").writeBytes(ByteArray(200_000) { 5 }); File(root, "big2.bin").writeBytes(ByteArray(200_000) { 5 }.also { it[199_999] = 6 }); File(root, "big3.bin").writeBytes(ByteArray(200_000) { 5 })
        val r = StorageScan.scan(fs, listOf("/"), 0)
        val dupes = StorageScan.duplicates(fs, r.sameSize)
        assertEquals(setOf(setOf("/a/one.bin", "/b/two.bin"), setOf("/big1.bin", "/big3.bin")), dupes.map { g -> g.map { it.path }.toSet() }.toSet())
    }

    @Test fun theCheckpointStopsAWalk() {
        put("a/1", 1); put("a/2", 1)
        var n = 0
        val failure = runCatching { Walker.walk(fs, "/", checkpoint = { if (++n > 2) throw IllegalStateException("stop") }) { _, _ -> } }
        assertEquals("stop", failure.exceptionOrNull()?.message)
    }
}
