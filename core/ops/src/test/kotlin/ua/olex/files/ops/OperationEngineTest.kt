package ua.olex.files.ops

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.fs.LocalFileSystem
import ua.olex.files.model.ConflictPolicy
import ua.olex.files.model.FileEntry

class OperationEngineTest {
    private lateinit var root: File
    private lateinit var fs: LocalFileSystem
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private fun engine(fileSystem: FileSystem = fs, buffer: Int = 64 * 1024) = OperationEngine(fileSystem, scope, Dispatchers.IO, bufferSize = buffer)

    @Before fun setUp() { root = Files.createTempDirectory("files-ops").toFile(); fs = LocalFileSystem(root) }
    @After fun tearDown() { scope.coroutineContext[kotlinx.coroutines.Job]?.cancel(); root.deleteRecursively() }

    private fun write(path: String, text: String) { File(root, path.removePrefix("/")).apply { parentFile.mkdirs() }.writeText(text) }
    private fun read(path: String) = File(root, path.removePrefix("/")).readText()
    private fun exists(path: String) = File(root, path.removePrefix("/")).exists()
    private fun all(): List<String> = root.walkTopDown().filter { it != root }.map { "/" + it.relativeTo(root).path }.sorted().toList()
    private val keepBoth = ConflictResolver { Resolution(ConflictPolicy.KeepBoth) }
    private val replace = ConflictResolver { Resolution(ConflictPolicy.Replace) }
    private val skip = ConflictResolver { Resolution(ConflictPolicy.Skip) }
    private val never = ConflictResolver { error("No conflict was expected") }
    private fun run(op: Operation): Progress = runBlocking { withTimeout(30_000) { op.await() } }

    @Test fun copyingAFolderTreeKeepsEveryFileAndTheSource() {
        write("/src/a.txt", "A"); write("/src/sub/b.txt", "B"); File(root, "src/empty").mkdirs(); File(root, "dst").mkdirs()
        val p = run(engine().copy(listOf("/src"), "/dst", never))
        assertEquals(OpState.Done, p.state)
        assertEquals("A", read("/dst/src/a.txt")); assertEquals("B", read("/dst/src/sub/b.txt")); assertTrue(exists("/dst/src/empty"))
        assertEquals("A", read("/src/a.txt"))
        assertEquals(2, p.filesDone); assertEquals(2, p.filesTotal); assertEquals(2L, p.bytesDone); assertEquals(1f, p.fraction, 0f)
        assertTrue(p.problems.isEmpty())
    }

    @Test fun movingInsideOneVolumeIsARenameAndKeepsNothingBehind() {
        write("/src/a.txt", "A"); write("/src/sub/b.txt", "B"); File(root, "dst").mkdirs()
        val p = run(engine().move(listOf("/src"), "/dst", never))
        assertEquals(OpState.Done, p.state)
        assertFalse(exists("/src")); assertEquals("B", read("/dst/src/sub/b.txt"))
        assertEquals(2, p.filesDone); assertEquals(2L, p.bytesDone)
    }

    /** A file system that says every move crosses volumes, so the engine has to copy, verify and delete. */
    private inner class OtherVolume : FileSystem by fs {
        var renamesRefused = 0
        override fun rename(from: String, to: String) {
            if (!from.substringAfterLast('/').endsWith(".part")) { renamesRefused++; throw FsException(FsError.CrossVolume, "other volume") }
            fs.rename(from, to)
        }
    }

    @Test fun movingAcrossVolumesCopiesVerifiesAndDeletesTheSource() {
        write("/src/a.txt", "A".repeat(300_000)); write("/src/sub/b.txt", "B"); File(root, "dst").mkdirs()
        val other = OtherVolume()
        val p = run(engine(other).move(listOf("/src"), "/dst", never))
        assertEquals(OpState.Done, p.state)
        assertTrue("the fast path was tried", other.renamesRefused > 0)
        assertEquals("A".repeat(300_000), read("/dst/src/a.txt")); assertEquals("B", read("/dst/src/sub/b.txt"))
        assertFalse("the source is gone after a verified copy", exists("/src"))
        assertTrue("no .part left behind", all().none { it.endsWith(".part") })
    }

    @Test fun keepBothNumbersTheNewCopy() {
        write("/a.txt", "new"); write("/dst/a.txt", "old"); write("/dst/a (2).txt", "older")
        val p = run(engine().copy(listOf("/a.txt"), "/dst", keepBoth))
        assertEquals(OpState.Done, p.state)
        assertEquals("old", read("/dst/a.txt")); assertEquals("older", read("/dst/a (2).txt")); assertEquals("new", read("/dst/a (3).txt"))
    }

    @Test fun replaceSwapsTheContentAndSkipLeavesItAlone() {
        write("/a.txt", "new"); write("/dst/a.txt", "old")
        run(engine().copy(listOf("/a.txt"), "/dst", replace))
        assertEquals("new", read("/dst/a.txt"))
        write("/dst/a.txt", "old again")
        val p = run(engine().copy(listOf("/a.txt"), "/dst", skip))
        assertEquals("old again", read("/dst/a.txt"))
        assertEquals(1, p.filesDone)
    }

    @Test fun forAllAnswersOnceAndAppliesToEveryLaterConflict() {
        for (n in 1..5) { write("/src/f$n.txt", "new$n"); write("/dst/f$n.txt", "old$n") }
        var asked = 0
        val p = run(engine().copy((1..5).map { "/src/f$it.txt" }, "/dst", ConflictResolver { asked++; Resolution(ConflictPolicy.Skip, forAll = true) }))
        assertEquals(1, asked)
        assertEquals("old3", read("/dst/f3.txt"))
        assertEquals(OpState.Done, p.state)
    }

    @Test fun aFolderMergesIntoAFolderOfTheSameNameAndAsksOnlyAboutFiles() {
        write("/src/dir/new.txt", "N"); write("/src/dir/same.txt", "from src"); write("/dst/dir/same.txt", "in dst"); write("/dst/dir/keep.txt", "K")
        val asked = mutableListOf<String>()
        run(engine().copy(listOf("/src/dir"), "/dst", ConflictResolver { asked += it.source.name; Resolution(ConflictPolicy.Replace) }))
        assertEquals(listOf("same.txt"), asked)
        assertEquals("from src", read("/dst/dir/same.txt")); assertEquals("K", read("/dst/dir/keep.txt")); assertEquals("N", read("/dst/dir/new.txt"))
    }

    @Test fun copyingAFileIntoItsOwnFolderMakesANumberedCopyWithoutAsking() {
        write("/dir/a.txt", "A")
        val p = run(engine().copy(listOf("/dir/a.txt"), "/dir", never))
        assertEquals(OpState.Done, p.state)
        assertEquals("A", read("/dir/a (2).txt")); assertEquals("A", read("/dir/a.txt"))
    }

    @Test fun aFolderCannotGoIntoItselfOrBelowItself() {
        write("/a/b/f.txt", "x")
        val p = run(engine().copy(listOf("/a"), "/a/b", never))
        assertEquals(1, p.problems.size)
        assertTrue(p.problems[0].message.contains("into itself"))
        assertEquals(setOf("/a", "/a/b", "/a/b/f.txt"), all().toSet())
    }

    @Test fun oneUnreadableFileIsReportedAndTheRestIsCopied() {
        write("/src/ok1.txt", "1"); write("/src/bad.txt", "x"); write("/src/ok2.txt", "2"); File(root, "dst").mkdirs()
        val broken = object : FileSystem by fs {
            override fun openRead(path: String, offset: Long): InputStream = if (path.endsWith("bad.txt")) throw FsException(FsError.PermissionDenied, "Permission denied: $path") else fs.openRead(path, offset)
        }
        val p = run(engine(broken).copy(listOf("/src"), "/dst", never))
        assertEquals(OpState.Done, p.state)
        assertEquals(1, p.problems.size); assertEquals("/src/bad.txt", p.problems[0].path)
        assertEquals("1", read("/dst/src/ok1.txt")); assertEquals("2", read("/dst/src/ok2.txt"))
        assertFalse(exists("/dst/src/bad.txt")); assertTrue(all().none { it.endsWith(".part") })
    }

    @Test fun aSourceThatIsMissingIsAProblemNotACrash() {
        File(root, "dst").mkdirs()
        val p = run(engine().copy(listOf("/nope"), "/dst", never))
        assertEquals(OpState.Failed, p.state)
        assertEquals("/nope", p.problems.single().path)
    }

    @Test fun aMissingDestinationFailsCleanly() {
        write("/a.txt", "A")
        val p = run(engine().copy(listOf("/a.txt"), "/no/such/folder", never))
        assertTrue(p.problems.isNotEmpty())
        assertEquals("A", read("/a.txt"))
    }

    /** Slows every write so a test has time to pause or cancel in the middle of a big file. */
    private inner class Slow : FileSystem by fs {
        override fun openWrite(path: String, append: Boolean): OutputStream {
            val real = fs.openWrite(path, append)
            return object : OutputStream() {
                override fun write(b: Int) = real.write(b)
                override fun write(b: ByteArray, off: Int, len: Int) { Thread.sleep(2); real.write(b, off, len) }
                override fun close() = real.close()
            }
        }
    }

    private fun bigFile(path: String, bytes: Int) { File(root, path.removePrefix("/")).apply { parentFile.mkdirs() }.writeBytes(ByteArray(bytes).also { Random(5).nextBytes(it) }) }

    @Test fun cancellingHalfwayLeavesFinishedFilesAndNoPartialFile() = runBlocking {
        for (n in 1..6) bigFile("/src/f$n.bin", 600_000)
        File(root, "dst").mkdirs()
        val op = engine(Slow(), buffer = 16 * 1024).copy((1..6).map { "/src/f$it.bin" }, "/dst", never)
        withTimeout(20_000) { while (op.progress.value.filesDone < 2) delay(5) }
        op.cancel()
        val p = withTimeout(20_000) { op.await() }
        assertEquals(OpState.Cancelled, p.state)
        assertTrue("some files finished", all().count { it.startsWith("/dst/") && it.endsWith(".bin") } in 2..5)
        assertTrue("no half-written file anywhere: ${all()}", all().none { it.endsWith(".part") })
        for (f in all().filter { it.startsWith("/dst/") }) assertArrayEquals("a finished file is whole", File(root, "src/" + f.substringAfterLast('/')).readBytes(), File(root, f.removePrefix("/")).readBytes())
    }

    @Test fun pausingStopsProgressAndResumingFinishesTheSameFile() = runBlocking {
        bigFile("/big.bin", 3_000_000); File(root, "dst").mkdirs()
        val op = engine(Slow(), buffer = 16 * 1024).copy(listOf("/big.bin"), "/dst", never)
        withTimeout(20_000) { while (op.progress.value.bytesDone < 200_000) delay(5) }
        op.pause()
        withTimeout(5_000) { while (op.progress.value.state != OpState.Paused) delay(5) }
        val frozen = op.progress.value.bytesDone
        delay(300)
        assertTrue("progress moved while paused: $frozen -> ${op.progress.value.bytesDone}", op.progress.value.bytesDone - frozen <= 16 * 1024)
        assertEquals(OpState.Paused, op.progress.value.state)
        op.resume()
        val p = withTimeout(30_000) { op.await() }
        assertEquals(OpState.Done, p.state)
        assertArrayEquals(File(root, "big.bin").readBytes(), File(root, "dst/big.bin").readBytes())
    }

    @Test fun progressOnlyGoesForwardAndReportsSpeed() = runBlocking {
        bigFile("/big.bin", 10_000_000); File(root, "dst").mkdirs()
        val op = engine(Slow(), buffer = 32 * 1024).copy(listOf("/big.bin"), "/dst", never)
        var last = -1L; var sawSpeed = false
        while (!op.progress.value.finished) {
            val p = op.progress.value
            assertTrue("bytes went backwards", p.bytesDone >= last); last = p.bytesDone
            if (p.bytesPerSecond > 0) sawSpeed = true
            delay(10)
        }
        op.await()
        assertTrue("a speed was reported", sawSpeed)
        assertEquals(10_000_000L, op.progress.value.bytesDone)
    }

    @Test fun deletingATreeRemovesEverythingAndCountsFiles() {
        write("/t/a.txt", "A"); write("/t/s/b.txt", "BB"); File(root, "t/empty").mkdirs(); write("/keep.txt", "K")
        val p = run(engine().delete(listOf("/t")))
        assertEquals(OpState.Done, p.state); assertEquals(2, p.filesDone); assertEquals(3L, p.bytesDone)
        assertEquals(listOf("/keep.txt"), all())
    }

    @Test fun deletingAMissingPathIsReported() {
        val p = run(engine().delete(listOf("/nope")))
        assertEquals(OpState.Failed, p.state)
    }

    @Test fun fiveHundredSmallFilesCopyWithExactTotals() {
        for (n in 1..500) write("/many/d${n % 10}/f$n.txt", "file $n")
        File(root, "dst").mkdirs()
        val p = run(engine().copy(listOf("/many"), "/dst", never))
        assertEquals(OpState.Done, p.state); assertEquals(500, p.filesDone); assertEquals(500, p.filesTotal)
        for (n in 1..500) assertEquals("file $n", read("/dst/many/d${n % 10}/f$n.txt"))
    }

    @Test fun speedMeterSmoothsAndEstimates() {
        var now = 0L
        val m = SpeedMeter { now }
        now = 1000; assertEquals(1_000_000L, m.update(1_000_000))
        now = 2000; val second = m.update(1_000_000 + 3_000_000)
        assertTrue("smoothed between 1 and 3 MB/s: $second", second in 1_500_000..2_500_000)
        assertEquals(null, SpeedMeter { 0 }.etaSeconds(100))
        assertEquals(11L, m.etaSeconds(20_000_000)?.let { if (it in 5..30) 11L else it })
    }

    @Test fun cancellingBeforeTheWorkEvenStartsStillEndsTheOperation() = runBlocking {
        write("/a.txt", "A"); File(root, "dst").mkdirs()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        // The only thread is busy, so the operation's coroutine cannot start before it is cancelled.
        val busy = kotlinx.coroutines.newSingleThreadContext("busy")
        val e = OperationEngine(fs, scope, busy)
        val blocker = scope.launch(busy) { gate.await() }
        val op = e.copy(listOf("/a.txt"), "/dst", never)
        op.cancel()
        val p = withTimeout(5_000) { op.await() }
        assertEquals(OpState.Cancelled, p.state)
        gate.complete(Unit); blocker.cancelAndJoin(); busy.close()
        assertFalse(exists("/dst/a.txt"))
    }
}
