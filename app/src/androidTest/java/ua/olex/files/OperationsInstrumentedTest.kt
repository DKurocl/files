package ua.olex.files

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.RandomAccessFile
import java.util.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
import ua.olex.files.model.Hashes
import ua.olex.files.ops.ConflictResolver
import ua.olex.files.ops.OpState
import ua.olex.files.ops.OperationEngine
import ua.olex.files.ops.Resolution

/**
 * The M3 proof on a real device: real files on the real file system, the real engine and the real
 * foreground service. Numbers it prints are emulator numbers, not the owner's phone.
 */
class OperationsInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val fs = LocalFileSystem(File("/"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = OperationEngine(fs, scope)
    private lateinit var work: File
    private val keepBoth = ConflictResolver { Resolution(ConflictPolicy.KeepBoth) }

    @Before fun setUp() {
        work = File(context.getExternalFilesDir(null), "m3-proof").also { it.deleteRecursively(); it.mkdirs() }
    }

    @After fun tearDown() { work.deleteRecursively() }

    private fun dir(name: String) = File(work, name).also { it.mkdirs() }
    private fun sha(f: File) = f.inputStream().use { Hashes.hex(it, "SHA-256") }
    private fun shell(command: String): String {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes().decodeToString() }
    }

    /** A big file that is cheap to make: sparse, with random blocks at the start, the middle and the end so a copy that loses data shows up in the hash. */
    private fun bigFile(file: File, size: Long) {
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(size)
            val block = ByteArray(1 shl 20).also { Random(7).nextBytes(it) }
            for (at in listOf(0L, size / 2, size - block.size)) { raf.seek(at); raf.write(block) }
        }
    }

    @Test fun fiveHundredSmallFilesCopyWithSameContent() = runBlocking<Unit> {
        val src = dir("small-src"); val dst = dir("small-dst")
        val rnd = Random(1)
        for (i in 0 until 500) File(src, "d${i % 10}/f$i.bin").also { it.parentFile!!.mkdirs() }.writeBytes(ByteArray(1_000 + rnd.nextInt(20_000)).also(rnd::nextBytes))
        val started = System.nanoTime()
        val p = withTimeout(120_000) { engine.copy(listOf(src.path), dst.path, keepBoth).await() }
        val ms = (System.nanoTime() - started) / 1_000_000
        assertEquals(OpState.Done, p.state); assertTrue(p.problems.toString(), p.problems.isEmpty())
        val copied = File(dst, "small-src")
        val files = copied.walkTopDown().filter { it.isFile }.toList()
        assertEquals(500, files.size)
        for (f in src.walkTopDown().filter { it.isFile }) assertEquals(f.relativeTo(src).path, f.length(), File(copied, f.relativeTo(src).path).length())
        for (i in listOf(0, 137, 499)) { val rel = "d${i % 10}/f$i.bin"; assertEquals(sha(File(src, rel)), sha(File(copied, rel))) }
        assertFalse(copied.walkTopDown().any { it.name.endsWith(".part") })
        android.util.Log.i("FilesM3", "FILES_500_COPY_MS $ms")
    }

    @Test fun oneGigabyteCopyPausesAndResumesAndEndsIdentical() = runBlocking<Unit> {
        val src = File(dir("big-src"), "big.bin"); val dst = dir("big-dst")
        bigFile(src, 1L shl 30)
        val started = System.nanoTime()
        val op = engine.copy(listOf(src.path), dst.path, keepBoth)
        withTimeout(120_000) { while (op.progress.value.bytesDone < 64L shl 20) delay(20) }
        op.pause()
        delay(500) // a chunk in flight may still land
        val frozen = op.progress.value.bytesDone
        delay(2_000)
        val later = op.progress.value.bytesDone
        assertEquals("no progress while paused", frozen, later)
        assertTrue("paused before the end", later < 1L shl 30)
        assertTrue(op.paused)
        op.resume()
        val p = withTimeout(300_000) { op.await() }
        val ms = (System.nanoTime() - started) / 1_000_000
        assertEquals(OpState.Done, p.state)
        val out = File(dst, "big.bin")
        assertEquals(src.length(), out.length())
        assertEquals(sha(src), sha(out))
        assertFalse(dst.listFiles()!!.any { it.name.endsWith(".part") })
        android.util.Log.i("FilesM3", "GB_COPY_PAUSE_RESUME_MS $ms PAUSED_AT_BYTES $frozen")
    }

    @Test fun cancelLeavesNoPartialFile() = runBlocking<Unit> {
        val src = File(dir("cancel-src"), "big.bin"); val dst = dir("cancel-dst")
        bigFile(src, 1L shl 30)
        val op = engine.copy(listOf(src.path), dst.path, keepBoth)
        withTimeout(120_000) { while (op.progress.value.bytesDone < 32L shl 20) delay(20) }
        op.cancel()
        val p = withTimeout(60_000) { op.await() }
        assertEquals(OpState.Cancelled, p.state)
        assertEquals("nothing is left in the target: ${dst.list()?.toList()}", 0, dst.list()!!.size)
        assertTrue(src.exists())
    }

    @Test fun keepBothNamesTheNewFileWithANumber() = runBlocking<Unit> {
        val src = File(dir("kb-src"), "report.txt").also { it.writeText("new") }
        val dst = dir("kb-dst"); File(dst, "report.txt").writeText("old")
        val p = withTimeout(30_000) { engine.copy(listOf(src.path), dst.path, keepBoth).await() }
        assertEquals(OpState.Done, p.state)
        assertEquals("old", File(dst, "report.txt").readText())
        assertEquals("new", File(dst, "report (2).txt").readText())
        assertEquals(setOf("report.txt", "report (2).txt"), dst.list()!!.toSet())
    }

    @Test fun theServiceRunsDuringAnOperationAndIsGoneFiveSecondsAfter() = runBlocking<Unit> {
        val services = (context.applicationContext as FilesApplication).services
        val src = File(dir("svc-src"), "big.bin"); val dst = dir("svc-dst")
        bigFile(src, 1L shl 30)
        val op = services.ops.copy(listOf(src.path), dst.path)
        withTimeout(60_000) { while (op.progress.value.bytesDone < 16L shl 20) delay(20) }
        var during = ""
        withTimeout(20_000) { while (!during.contains("OperationService")) { during = shell("dumpsys activity services ua.olex.files"); delay(250) } }
        assertEquals(OpState.Done, withTimeout(300_000) { op.await() }.state)
        delay(5_000)
        val after = shell("dumpsys activity services ua.olex.files")
        assertFalse("service still running 5 s after the operation:\n$after", after.contains("OperationService"))
        services.center.dismissFinished()
    }
}
