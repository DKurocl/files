package ua.olex.files.model

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoriesDuplicatesTest {
    @Test fun categoriesByExtension() {
        val cases = mapOf("a.JPG" to Category.Images, "clip.mkv" to Category.Video, "song.flac" to Category.Audio, "doc.pdf" to Category.Documents,
            "app.apk" to Category.Apks, "x.tar.gz" to Category.Archives, "bundle.xapk" to Category.Apks, "README" to Category.Other, ".hidden" to Category.Other, "фото.heic" to Category.Images)
        for ((name, category) in cases) assertEquals(name, category, Categories.of(name))
    }

    private fun f(path: String, size: Long) = FileEntry(path, false, size)

    @Test fun onlyFilesOfTheSameSizeAreHashed() {
        val hashed = mutableListOf<String>()
        val files = listOf(f("/a", 10), f("/b", 10), f("/c", 20), f("/d", 30), f("/e", 30), f("/f", 0), f("/g", 0))
        val content = mapOf("/a" to "x", "/b" to "x", "/d" to "y", "/e" to "z")
        val groups = Duplicates.group(files) { hashed += it.path; content[it.path] }
        assertEquals(listOf(listOf("/a", "/b")), groups.map { g -> g.map { it.path } })
        assertTrue("/c and the empty files must never be hashed: $hashed", hashed.none { it in setOf("/c", "/f", "/g") })
    }

    @Test fun groupsAreOrderedByWastedBytes() {
        val files = listOf(f("/a1", 100), f("/a2", 100), f("/b1", 10), f("/b2", 10), f("/b3", 10))
        val groups = Duplicates.group(files) { it.path.substring(1, 2) }
        assertEquals(listOf(listOf("/a1", "/a2"), listOf("/b1", "/b2", "/b3")), groups.map { g -> g.map { it.path } })
        assertEquals(100L, Duplicates.wasted(groups[0]))
        assertEquals(20L, Duplicates.wasted(groups[1]))
    }

    @Test fun aFailingHashLeavesTheFileOut() {
        val files = listOf(f("/a", 5), f("/b", 5))
        assertTrue(Duplicates.group(files) { if (it.path == "/a") null else "h" }.isEmpty())
    }

    @Test fun hashesMatchKnownVectors() {
        val data = "abc".toByteArray()
        assertEquals("900150983cd24fb0d6963f7d28e17f72", Hashes.hex(ByteArrayInputStream(data), "MD5"))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Hashes.hex(ByteArrayInputStream(data), "SHA-256"))
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", Hashes.hex(ByteArrayInputStream(ByteArray(0)), "MD5"))
    }
}
