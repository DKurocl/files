package ua.olex.files.fs

import java.security.MessageDigest
import java.util.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * The behaviour every [FileSystem] must have, whatever it talks to. Each implementation subclasses
 * this with a fixture that provides an empty file system, so the phone, an SMB share, an SFTP server
 * and a WebDAV server are all held to the same promises.
 */
abstract class FileSystemContract {
    /** An empty file system and the ways to arrange what some tests need. Optional hooks are null where an implementation cannot offer them. */
    class Fixture(
        val fs: FileSystem,
        val close: () -> Unit = {},
        /** Creates a symbolic link at [link] pointing at [target], both absolute in this file system. */
        val symlink: ((link: String, target: String) -> Unit)? = null,
        /** Makes [path] unreadable; returns false when that is not possible here (running as root, for instance). */
        val denyRead: ((path: String) -> Boolean)? = null,
        /** Characters this kind of server refuses in a name (SMB refuses " < > | : * ?); the odd-names test leaves such names out. */
        val refusedChars: String = "",
        /** The longest name, in bytes, this server can also delete again. */
        val longestName: Int = 255,
        /** True for servers that treat "A.txt" and "a.txt" as one name (SMB shares do). */
        val caseInsensitive: Boolean = false,
    )

    protected abstract fun open(): Fixture

    private lateinit var fixture: Fixture
    protected val fs: FileSystem get() = fixture.fs

    @Before fun setUpFixture() { fixture = open() }
    @After fun tearDownFixture() { if (::fixture.isInitialized) fixture.close() }

    private fun write(path: String, bytes: ByteArray) = fs.openWrite(path).use { it.write(bytes) }
    private fun write(path: String, text: String) = write(path, text.toByteArray())
    private fun read(path: String) = fs.openRead(path).use { it.readBytes() }
    private fun names(path: String) = fs.list(path).map { it.name }.sorted()

    private fun failsWith(error: FsError, block: () -> Unit) {
        try { block() } catch (e: FsException) { assertEquals(e.message, error, e.error); return }
        fail("Expected $error but nothing was thrown")
    }

    @Test fun anEmptyRootIsAnEmptyFolder() {
        assertTrue(fs.list("/").isEmpty())
        val root = fs.stat("/")
        assertNotNull(root)
        assertTrue(root!!.isDirectory)
    }

    @Test fun whatIsWrittenIsRead() {
        val data = ByteArray(1000) { (it * 7).toByte() }
        write("/a.bin", data)
        assertArrayEquals(data, read("/a.bin"))
        val entry = fs.stat("/a.bin")!!
        assertFalse(entry.isDirectory)
        assertEquals(1000L, entry.size)
        assertEquals("a.bin", entry.name)
    }

    @Test fun anEmptyFileIsAFile() {
        write("/empty", ByteArray(0))
        assertEquals(0L, fs.stat("/empty")!!.size)
        assertEquals(0, read("/empty").size)
        assertEquals(listOf("empty"), names("/"))
    }

    @Test fun readingFromAnOffset() {
        write("/a", "0123456789")
        assertEquals("456789", String(fs.openRead("/a", 4).use { it.readBytes() }))
        assertEquals("", String(fs.openRead("/a", 10).use { it.readBytes() }))
    }

    @Test fun writingAgainTruncatesAndAppendAppends() {
        write("/a", "long content here")
        write("/a", "short")
        assertEquals("short", String(read("/a")))
        fs.openWrite("/a", append = true).use { it.write(" and more".toByteArray()) }
        assertEquals("short and more", String(read("/a")))
        assertEquals(14L, fs.stat("/a")!!.size)
    }

    @Test fun aLargeFileSurvivesIntact() {
        val data = ByteArray(5 * 1024 * 1024).also { Random(1).nextBytes(it) }
        fs.openWrite("/big.bin").use { out -> var i = 0; while (i < data.size) { val n = minOf(64 * 1024, data.size - i); out.write(data, i, n); i += n } }
        assertEquals(data.size.toLong(), fs.stat("/big.bin")!!.size)
        val sum = MessageDigest.getInstance("SHA-256")
        fs.openRead("/big.bin").use { input -> val buf = ByteArray(32 * 1024); while (true) { val n = input.read(buf); if (n < 0) break; sum.update(buf, 0, n) } }
        assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(data), sum.digest())
    }

    @Test fun foldersListTheirChildrenWithTypeAndSize() {
        fs.mkdir("/d")
        write("/d/f.txt", "hello")
        fs.mkdir("/d/sub")
        val entries = fs.list("/d").associateBy { it.name }
        assertEquals(setOf("f.txt", "sub"), entries.keys)
        assertTrue(entries.getValue("sub").isDirectory)
        assertFalse(entries.getValue("f.txt").isDirectory)
        assertEquals(5L, entries.getValue("f.txt").size)
        assertEquals("/d/f.txt", entries.getValue("f.txt").path)
    }

    @Test fun hiddenFilesAreFlaggedByTheirDot() {
        write("/.secret", "x"); write("/plain", "x")
        val e = fs.list("/").associateBy { it.name }
        assertTrue(e.getValue(".secret").isHidden)
        assertFalse(e.getValue("plain").isHidden)
    }

    @Test fun mkdirAndMkdirs() {
        fs.mkdir("/a")
        failsWith(FsError.AlreadyExists) { fs.mkdir("/a") }
        failsWith(FsError.NotFound) { fs.mkdir("/x/y") }
        fs.mkdirs("/p/q/r")
        assertTrue(fs.stat("/p/q/r")!!.isDirectory)
        fs.mkdirs("/p/q/r")
    }

    @Test fun missingThingsAreNotFound() {
        assertNull(fs.stat("/nope"))
        failsWith(FsError.NotFound) { fs.list("/nope") }
        failsWith(FsError.NotFound) { fs.openRead("/nope").close() }
        failsWith(FsError.NotFound) { fs.delete("/nope") }
        failsWith(FsError.NotFound) { fs.rename("/nope", "/other") }
        failsWith(FsError.NotFound) { fs.openWrite("/no/parent/f").close() }
    }

    @Test fun foldersAndFilesAreNotMixedUp() {
        fs.mkdir("/d"); write("/f", "x")
        failsWith(FsError.NotADirectory) { fs.list("/f") }
        failsWith(FsError.IsADirectory) { fs.openRead("/d").close() }
        failsWith(FsError.IsADirectory) { fs.openWrite("/d").close() }
    }

    @Test fun renameMovesFilesAndWholeFolders() {
        write("/a.txt", "A")
        fs.rename("/a.txt", "/b.txt")
        assertNull(fs.stat("/a.txt"))
        assertEquals("A", String(read("/b.txt")))
        fs.mkdirs("/src/inner"); write("/src/inner/f", "F")
        fs.mkdir("/dst")
        fs.rename("/src", "/dst/moved")
        assertNull(fs.stat("/src"))
        assertEquals("F", String(read("/dst/moved/inner/f")))
    }

    @Test fun renameNeverOverwrites() {
        write("/a", "A"); write("/b", "B")
        failsWith(FsError.AlreadyExists) { fs.rename("/a", "/b") }
        assertEquals("A", String(read("/a")))
        assertEquals("B", String(read("/b")))
    }

    @Test fun aFolderCannotMoveIntoItself() {
        fs.mkdirs("/a/b")
        try { fs.rename("/a", "/a/b/c") } catch (e: FsException) { return }
        fail("A folder moved into itself")
    }

    @Test fun deleteRemovesFilesAndGuardsNonEmptyFolders() {
        write("/f", "x")
        fs.delete("/f")
        assertNull(fs.stat("/f"))
        fs.mkdirs("/d/e"); write("/d/e/f", "x")
        failsWith(FsError.NotEmpty) { fs.delete("/d") }
        assertTrue(fs.stat("/d/e/f") != null)
        fs.delete("/d", recursive = true)
        assertNull(fs.stat("/d"))
        fs.mkdir("/empty")
        fs.delete("/empty")
        assertNull(fs.stat("/empty"))
    }

    @Test fun theRootCannotBeDeleted() {
        try { fs.delete("/", recursive = true) } catch (e: FsException) { return }
        fail("The root was deleted")
    }

    @Test fun namesInEveryScriptAndWithOddCharacters() {
        val odd = listOf("Фото відпустки 2024.jpg", "日本語のファイル.txt", "emoji 😀 file.txt", "a b  c.txt", "UPPER.TXT", "upper.txt", "ą-ę-ć.txt", "with'quote\".txt", "100% real & true.txt", "naïve résumé.pdf")
            .filter { name -> name.none { it in fixture.refusedChars } }
            .let { all -> if (fixture.caseInsensitive) all.filter { it != "upper.txt" } else all }
        for ((i, name) in odd.withIndex()) write("/$name", "content $i")
        assertEquals(odd.sorted(), names("/"))
        for ((i, name) in odd.withIndex()) assertEquals("content $i", String(read("/$name")))
        fs.mkdir("/Музика"); write("/Музика/пісня.mp3", "x")
        assertEquals(listOf("пісня.mp3"), names("/Музика"))
    }

    @Test fun namesThatDifferOnlyInCaseAreTwoFiles() {
        write("/Case.txt", "one"); write("/case.txt", "two")
        // A case-insensitive store may merge them; then it must do so consistently, never lose the last write.
        val list = names("/")
        if (list.size == 2) { assertEquals("one", String(read("/Case.txt"))); assertEquals("two", String(read("/case.txt"))) }
        else assertEquals("two", String(read("/Case.txt")).also { })
    }

    @Test fun deepAndLongPaths() {
        var path = ""
        repeat(30) { path += "/" + "d".repeat(60) + it }
        fs.mkdirs(path)
        write("$path/leaf.txt", "deep")
        assertEquals("deep", String(read("$path/leaf.txt")))
        assertTrue(path.length > 1800)
        fs.delete("/" + "d".repeat(60) + "0", recursive = true)
        assertNull(fs.stat("/" + "d".repeat(60) + "0"))
    }

    @Test fun aNameOfTwoHundredFiftyFiveBytesWorks() {
        val name = "x".repeat(fixture.longestName - 4) + ".txt"
        write("/$name", "long name")
        assertEquals(listOf(name), names("/"))
    }

    @Test fun symbolicLinksAreFlaggedFollowedAndRemovedWithoutTouchingTheirTarget() {
        val link = fixture.symlink
        assumeTrue("symbolic links are not offered here", link != null)
        fs.mkdir("/real"); write("/real/f", "target data")
        link!!("/alias", "/real")
        val entries = fs.list("/").associateBy { it.name }
        assertTrue(entries.getValue("alias").isSymlink)
        assertFalse(entries.getValue("real").isSymlink)
        assertTrue("a link to a folder is shown as a folder", entries.getValue("alias").isDirectory)
        assertEquals("target data", String(read("/alias/f")))
        fs.delete("/alias")
        assertNull(fs.stat("/alias"))
        assertEquals("target data", String(read("/real/f")))
    }

    @Test fun recursiveDeleteDoesNotFollowALinkOut() {
        val link = fixture.symlink
        assumeTrue("symbolic links are not offered here", link != null)
        fs.mkdirs("/keep"); write("/keep/precious", "do not delete")
        fs.mkdir("/victim")
        link!!("/victim/out", "/keep")
        fs.delete("/victim", recursive = true)
        assertNull(fs.stat("/victim"))
        assertEquals("do not delete", String(read("/keep/precious")))
    }

    @Test fun anUnreadableFileIsPermissionDenied() {
        val deny = fixture.denyRead
        assumeTrue("permissions cannot be denied here", deny != null)
        write("/secret", "x")
        assumeTrue("running as a user that ignores permissions", deny!!("/secret"))
        failsWith(FsError.PermissionDenied) { fs.openRead("/secret").close() }
    }

    @Test fun pathsAreNormalisedAndCannotEscape() {
        write("/a", "x")
        assertNotNull(fs.stat("/./a"))
        assertNotNull(fs.stat("//a"))
        assertNotNull(fs.stat("/d/../a"))
        // ".." above the root stays at the root.
        assertNotNull(fs.stat("/../../a"))
    }
}
