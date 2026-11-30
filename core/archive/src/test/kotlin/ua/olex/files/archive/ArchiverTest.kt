package ua.olex.files.archive

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ua.olex.files.fs.LocalFileSystem
import ua.olex.files.model.ConflictPolicy
import ua.olex.files.ops.ConflictResolver
import ua.olex.files.ops.OpState
import ua.olex.files.ops.OperationEngine
import ua.olex.files.ops.Resolution

/** Extracting and packing, end to end on real files: what goes in comes out byte for byte. */
class ArchiverTest {
    private val root = Files.createTempDirectory("archiver").toFile()
    private val fs = LocalFileSystem(File("/"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = OperationEngine(fs, scope)
    private val temp = File(root, "tmp")
    private val keepBoth = ConflictResolver { Resolution(ConflictPolicy.KeepBoth) }

    @Before fun setUp() { temp.mkdirs() }
    @After fun tearDown() { root.deleteRecursively() }

    private fun dir(name: String) = File(root, name).also { it.mkdirs() }

    private fun digests(dir: File) = dir.walkTopDown().filter { it.isFile }.associate { it.relativeTo(dir).invariantSeparatorsPath to Fixtures.sha256(it.inputStream()) }
    private val expectedDigests get() = Fixtures.files.mapValues { it.value.second }

    private fun extract(name: String, into: File, password: String? = null, only: Set<String>? = null, base: String = "", resolver: ConflictResolver = keepBoth) = runBlocking {
        withTimeout(60_000) { Archiver.extract(engine, fs, Fixtures.file(name), temp, password?.toCharArray(), only, base, into.path, resolver).await() }
    }

    @Test fun extractingEveryFormatGivesTheExactTree() {
        for ((name, password) in listOf("plain.zip" to null, "plain.7z" to null, "plain.tar" to null, "plain.tar.gz" to null, "plain.tar.xz" to null, "plain.tar.bz2" to null,
            "aes.zip" to Fixtures.password, "zipcrypto.zip" to "secret-zipcrypto", "encrypted.7z" to Fixtures.password)) {
            val out = dir("out-$name")
            val p = extract(name, out, password)
            assertEquals("$name ${p.problems}", OpState.Done, p.state)
            assertEquals("$name tree", expectedDigests, digests(out))
            for (d in Fixtures.dirs) assertTrue("$name folder $d", File(out, d).isDirectory)
            assertFalse("$name leaves no partial files", out.walkTopDown().any { it.name.endsWith(".part") })
            assertEquals(Fixtures.files.size, p.filesDone)
        }
    }

    @Test fun packingThenUnpackingIsTheIdentityForEveryWritableFormat() {
        val source = dir("source"); extract("plain.zip", source)
        for ((format, password) in listOf(ArchiveFormat.Zip to null, ArchiveFormat.SevenZ to null, ArchiveFormat.Tar to null, ArchiveFormat.TarGz to null, ArchiveFormat.TarXz to null, ArchiveFormat.TarBz2 to null,
            ArchiveFormat.Zip to "s3cret д", ArchiveFormat.SevenZ to "s3cret д")) {
            val target = File(root, "packed-${format.extension}-${password != null}.${format.extension}")
            val packed = runBlocking { withTimeout(60_000) { Archiver.compress(engine, fs, source.listFiles()!!.map { it.path }, target, format, password?.toCharArray()).await() } }
            assertEquals("${format.label} ${packed.problems}", OpState.Done, packed.state)
            assertTrue(target.isFile); assertFalse(File(root, ".${target.name}.part").exists())
            assertEquals(format, ArchiveFormats.detect(target))
            val out = dir("unpacked-${target.name}")
            val p = runBlocking { withTimeout(60_000) { Archiver.extract(engine, fs, target, temp, password?.toCharArray(), null, "", out.path, keepBoth).await() } }
            assertEquals("${format.label} ${p.problems}", OpState.Done, p.state)
            assertEquals("${format.label} password=${password != null}", expectedDigests, digests(out))
            assertTrue("empty folder survives ${format.label}", File(out, "docs/empty folder").isDirectory)
        }
    }

    @Test fun anEncryptedArchiveNeedsItsPasswordToBeWritten() {
        val source = dir("pw-source"); extract("plain.zip", source)
        for (format in listOf(ArchiveFormat.Zip, ArchiveFormat.SevenZ)) {
            val target = File(root, "locked.${format.extension}")
            runBlocking { Archiver.compress(engine, fs, listOf(File(source, "readme.txt").path), target, format, "pw".toCharArray()).await() }
            Archives.open(target, temp, "pw".toCharArray()).use { assertTrue("${format.label} is protected", it.needsPassword) }
            try { Archives.open(target, temp, "other".toCharArray()).close(); throw AssertionError("opened with a wrong password") } catch (_: WrongPassword) {}
        }
    }

    @Test fun aWrongPasswordFailsTheOperationAndWritesNothing() {
        val out = dir("wrong")
        val p = extract("aes.zip", out, "nope")
        assertEquals(OpState.Failed, p.state)
        assertEquals(0, out.list()!!.size)
    }

    @Test fun selectedItemsLandUnderTheirOwnNameRelativeToTheFolderBeingViewed() {
        val out = dir("selected")
        val p = extract("plain.7z", out, only = setOf("docs/deep", "docs/note.txt"), base = "docs")
        assertEquals(p.problems.toString(), OpState.Done, p.state)
        assertEquals(setOf("note.txt", "deep/er/still/file with spaces.dat"), digests(out).keys)
        assertEquals(Fixtures.files.getValue("docs/note.txt").second, digests(out).getValue("note.txt"))
    }

    @Test fun aTakenNameKeepsBothReplacesOrSkips() {
        val keep = dir("keep"); File(keep, "readme.txt").writeText("mine")
        extract("plain.zip", keep, only = setOf("readme.txt"))
        assertEquals("mine", File(keep, "readme.txt").readText()); assertEquals(Fixtures.files.getValue("readme.txt").second, Fixtures.sha256(File(keep, "readme (2).txt").inputStream()))
        val replace = dir("replace"); File(replace, "readme.txt").writeText("mine")
        extract("plain.zip", replace, only = setOf("readme.txt"), resolver = ConflictResolver { Resolution(ConflictPolicy.Replace) })
        assertEquals(Fixtures.files.getValue("readme.txt").second, Fixtures.sha256(File(replace, "readme.txt").inputStream()))
        val skip = dir("skip"); File(skip, "readme.txt").writeText("mine")
        val p = extract("plain.zip", skip, only = setOf("readme.txt"), resolver = ConflictResolver { Resolution(ConflictPolicy.Skip) })
        assertEquals(OpState.Done, p.state); assertEquals("mine", File(skip, "readme.txt").readText()); assertEquals(listOf("readme.txt"), skip.list()!!.toList())
    }

    @Test fun forAllAnswersTheQuestionOnlyOnce() {
        val out = dir("forall"); File(out, "readme.txt").writeText("a"); File(out, "empty.bin").writeText("b")
        var asked = 0
        val p = extract("plain.tar", out, only = setOf("readme.txt", "empty.bin"), resolver = ConflictResolver { asked++; Resolution(ConflictPolicy.KeepBoth, forAll = true) })
        assertEquals(OpState.Done, p.state); assertEquals(1, asked)
        assertEquals(setOf("readme.txt", "readme (2).txt", "empty.bin", "empty (2).bin"), out.list()!!.toSet())
    }

    @Test fun stoppingAtAConflictCancelsAndLeavesNoPartialFile() {
        val out = dir("stop"); File(out, "readme.txt").writeText("a")
        val p = extract("plain.zip", out, resolver = ConflictResolver { Resolution(ConflictPolicy.Skip, cancel = true) })
        assertEquals(OpState.Cancelled, p.state)
        assertFalse(out.walkTopDown().any { it.name.endsWith(".part") })
    }

    @Test fun cancelWhilePackingLeavesNeitherTheArchiveNorAPartialFile() {
        val big = dir("big"); val data = File(big, "data.bin")
        data.outputStream().use { o -> val block = ByteArray(1 shl 20).also { java.util.Random(3).nextBytes(it) }; repeat(120) { o.write(block) } }
        val target = File(root, "big.7z")
        val op = Archiver.compress(engine, fs, listOf(data.path), target, ArchiveFormat.SevenZ)
        runBlocking { withTimeout(30_000) { while (op.progress.value.bytesDone < 4_000_000) kotlinx.coroutines.delay(10) } }
        op.cancel()
        val p = runBlocking { withTimeout(30_000) { op.await() } }
        assertEquals(OpState.Cancelled, p.state)
        assertFalse(target.exists()); assertFalse(File(root, ".big.7z.part").exists())
    }

    @Test fun pauseStopsProgressUntilResumed() {
        val src = dir("pause-src"); val data = File(src, "data.bin")
        data.outputStream().use { o -> val block = ByteArray(1 shl 20).also { java.util.Random(4).nextBytes(it) }; repeat(60) { o.write(block) } }
        val target = File(root, "pause.tar")
        val op = Archiver.compress(engine, fs, listOf(data.path), target, ArchiveFormat.Tar)
        runBlocking { withTimeout(30_000) { while (op.progress.value.bytesDone < 2_000_000) kotlinx.coroutines.delay(5) } }
        op.pause(); runBlocking { kotlinx.coroutines.delay(300) }
        val frozen = op.progress.value.bytesDone; runBlocking { kotlinx.coroutines.delay(500) }
        assertEquals(frozen, op.progress.value.bytesDone)
        op.resume()
        assertEquals(OpState.Done, runBlocking { withTimeout(60_000) { op.await() } }.state)
        assertEquals(data.length(), ArchiveReaderSize.of(target))
    }
}

private object ArchiveReaderSize { fun of(f: File): Long = Archives.open(f, f.parentFile).use { r -> r.entries.sumOf { maxOf(it.size, 0) } } }
