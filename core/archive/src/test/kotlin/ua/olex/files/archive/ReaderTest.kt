package ua.olex.files.archive

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Every JVM-readable fixture lists as expected and extracts byte-exact (RAR is native and is proven on the emulator). */
class ReaderTest {
    private val temp = Files.createTempDirectory("archive-test").toFile()

    private fun open(name: String, password: String? = null) = Archives.open(Fixtures.file(name), temp, password?.toCharArray())

    private fun assertWholeTree(name: String, password: String? = null) {
        open(name, password).use { reader ->
            val listed = reader.entries
            assertEquals("$name files", Fixtures.files.keys, listed.filter { !it.isDirectory }.map { it.path }.toSet())
            assertEquals("$name folders", Fixtures.dirs, listed.filter { it.isDirectory }.map { it.path }.toSet())
            for (e in listed.filter { !it.isDirectory }) assertEquals("$name size of ${e.path}", Fixtures.files.getValue(e.path).first, e.size)
            // Parents come before children, so a flat extraction can create folders in listing order.
            val seen = HashSet<String>()
            for (e in listed) { val parent = e.path.substringBeforeLast('/', ""); assertTrue("$name: ${e.path} before its parent", parent.isEmpty() || parent in seen); seen += e.path }
            val digests = HashMap<String, String>()
            reader.read { e, data -> if (!e.isDirectory) digests[e.path] = Fixtures.sha256(data) }
            assertEquals("$name content", Fixtures.files.mapValues { it.value.second }, digests)
        }
    }

    @Test fun zip() = assertWholeTree("plain.zip")
    @Test fun sevenZ() = assertWholeTree("plain.7z")
    @Test fun tar() = assertWholeTree("plain.tar")
    @Test fun tarGz() = assertWholeTree("plain.tar.gz")
    @Test fun tarXz() = assertWholeTree("plain.tar.xz")
    @Test fun tarBz2() = assertWholeTree("plain.tar.bz2")
    @Test fun aesZipWithItsPassword() = assertWholeTree("aes.zip", Fixtures.password)
    @Test fun zipCryptoWithItsPassword() = assertWholeTree("zipcrypto.zip", "secret-zipcrypto")
    @Test fun encryptedSevenZWithItsPassword() = assertWholeTree("encrypted.7z", Fixtures.password)

    @Test fun formatsAreRecognisedByContentNotByName() {
        val renamed = File(temp, "mystery.bin")
        for ((name, format) in listOf("plain.zip" to ArchiveFormat.Zip, "plain.7z" to ArchiveFormat.SevenZ, "plain.tar" to ArchiveFormat.Tar, "plain.tar.gz" to ArchiveFormat.TarGz,
            "plain.tar.xz" to ArchiveFormat.TarXz, "plain.tar.bz2" to ArchiveFormat.TarBz2, "note.txt.gz" to ArchiveFormat.Gz, "note.txt.xz" to ArchiveFormat.Xz, "note.txt.bz2" to ArchiveFormat.Bz2,
            "rar4.rar" to ArchiveFormat.Rar, "rar5.rar" to ArchiveFormat.Rar, "aes.zip" to ArchiveFormat.Zip)) {
            Fixtures.file(name).copyTo(renamed, overwrite = true)
            assertEquals(name, format, ArchiveFormats.detect(renamed))
        }
        File(temp, "plain.txt").also { it.writeText("just text") }.let { assertEquals(null, ArchiveFormats.detect(it)) }
        File(temp, "empty").also { it.writeBytes(ByteArray(0)) }.let { assertEquals(null, ArchiveFormats.detect(it)) }
    }

    @Test fun singleCompressedFilesHaveOneEntryNamedWithoutTheExtension() {
        for (name in listOf("note.txt.gz", "note.txt.xz", "note.txt.bz2")) open(name).use { r ->
            assertEquals(listOf("note.txt"), r.entries.map { it.path })
            var text = ""
            r.read { _, data -> text = data.readBytes().decodeToString() }
            assertEquals("Купити хліб\n", text)
        }
    }

    @Test fun readingOnlyTheNamedEntries() {
        for (name in listOf("plain.zip", "plain.7z", "plain.tar.gz")) open(name).use { r ->
            val got = mutableListOf<String>()
            r.read(setOf("readme.txt", "docs/note.txt")) { e, data -> got += e.path; data.readBytes() }
            assertEquals(name, setOf("readme.txt", "docs/note.txt"), got.toSet())
            assertEquals(name, 2, got.size)
        }
    }

    @Test fun anEncryptedZipListsWithoutAPasswordButAsksForItToRead() {
        open("aes.zip").use { r ->
            assertTrue(r.needsPassword)
            assertTrue(r.entries.any { it.path == "data/random.bin" })
            try { r.read { _, d -> d.readBytes() }; fail("read without a password") } catch (_: PasswordRequired) {}
        }
    }

    @Test fun aWrongPasswordIsToldAtOnce() {
        for ((name, wrong) in listOf("aes.zip" to "nope", "zipcrypto.zip" to "nope", "encrypted.7z" to "nope")) {
            try { open(name, wrong).close(); fail("$name opened with a wrong password") } catch (_: WrongPassword) {}
        }
    }

    @Test fun aHeaderEncryptedSevenZNeedsThePasswordEvenToList() {
        try { open("encrypted.7z").close(); fail("opened without a password") } catch (_: PasswordRequired) {}
    }

    @Test fun notAnArchiveIsRefused() {
        val text = File(temp, "x.zip").also { it.writeText("hello") }
        try { Archives.open(text, temp).close(); fail("opened text") } catch (_: UnsupportedArchive) {}
    }

    @Test fun pathsThatLeaveTheirFolderAreDropped() {
        assertEquals("a/b.txt", ArchivePaths.clean("./a//b.txt"))
        assertEquals("a/b", ArchivePaths.clean("a\\b/"))
        assertEquals(null, ArchivePaths.clean("../evil.txt"))
        assertEquals(null, ArchivePaths.clean("a/../../evil.txt"))
        assertEquals(null, ArchivePaths.clean("/"))
        assertEquals("etc/passwd", ArchivePaths.clean("/etc/passwd"))
    }

    @Test fun impliedFoldersAreAddedParentsFirst() {
        val listed = ArchivePaths.withParents(listOf(ArchiveEntry("a/b/c.txt", false, 1, 0), ArchiveEntry("z.txt", false, 1, 0)))
        assertEquals(listOf("a", "a/b", "a/b/c.txt", "z.txt"), listed.map { it.path })
        assertTrue(listed[0].isDirectory && listed[1].isDirectory); assertFalse(listed[2].isDirectory)
    }
}
