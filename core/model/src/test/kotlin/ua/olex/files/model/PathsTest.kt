package ua.olex.files.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PathsTest {
    @Test fun normalizeCleansEveryOddForm() {
        val cases = mapOf(
            "/" to "/", "" to "/", "//" to "/", "/a/b/" to "/a/b", "/a//b" to "/a/b", "/a/./b" to "/a/b", "/a/b/.." to "/a",
            "/a/../../b" to "/b", "a/b" to "/a/b", "/.." to "/", "/a/b/../../.." to "/", "/Музика/Фото 1" to "/Музика/Фото 1",
        )
        for ((input, expected) in cases) assertEquals("normalize '$input'", expected, Paths.normalize(input))
    }

    @Test fun parentAndName() {
        assertNull(Paths.parent("/"))
        assertEquals("/", Paths.parent("/a"))
        assertEquals("/a", Paths.parent("/a/b"))
        assertEquals("b", Paths.name("/a/b/"))
        assertEquals("", Paths.name("/"))
        assertEquals("日本語.txt", Paths.name("/ドキュメント/日本語.txt"))
    }

    @Test fun joinRejectsASlashInAName() {
        assertEquals("/a/b", Paths.join("/a", "b"))
        assertEquals("/b", Paths.join("/", "b"))
        assertThrows(IllegalArgumentException::class.java) { Paths.join("/a", "b/c") }
    }

    @Test fun extensionTable() {
        val cases = mapOf("a.txt" to "txt", "A.TXT" to "txt", "a.tar.gz" to "gz", ".bashrc" to "", "noext" to "", "trailing." to "", "a.b.c" to "c", "фото.JPG" to "jpg")
        for ((name, ext) in cases) assertEquals(name, ext, Paths.extension(name))
        assertEquals("a.b", Paths.nameWithoutExtension("a.b.c"))
        assertEquals(".bashrc", Paths.nameWithoutExtension(".bashrc"))
    }

    @Test fun breadcrumbHasEveryFolderWithItsFullPath() {
        assertEquals(listOf("" to "/"), Paths.breadcrumb("/"))
        assertEquals(listOf("" to "/", "storage" to "/storage", "emulated" to "/storage/emulated", "0" to "/storage/emulated/0"), Paths.breadcrumb("/storage/emulated/0/"))
    }

    @Test fun isInsideIsStrictAndSegmentAware() {
        assertTrue(Paths.isInside("/a/b", "/a"))
        assertTrue(Paths.isInside("/a", "/"))
        assertFalse(Paths.isInside("/a", "/a"))
        assertFalse("/ab is not inside /a", Paths.isInside("/ab", "/a"))
        assertFalse(Paths.isInside("/", "/"))
    }
}
