package ua.olex.files.ops

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.model.ConflictPolicy
import ua.olex.files.model.Conflicts
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/**
 * Copies, moves and deletes, one operation at a time per call, off the main thread.
 *
 * Promises:
 *  - A file is written under a hidden ".part" name and renamed only when its size has been checked, so
 *    a cancel or a crash never leaves a half-written file under the real name; the ".part" is removed.
 *  - A move inside one volume is a rename (instant). Across volumes it copies, verifies, then deletes
 *    the source file, file by file, so a failure halfway loses nothing.
 *  - Pause stops within one buffer and resumes the same stream; cancel keeps what was finished.
 *  - A failure on one file is recorded as a [Problem] and the rest carries on.
 */
class OperationEngine(
    private val fs: FileSystem,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val bufferSize: Int = 256 * 1024,
) {
    private val ids = AtomicLong(1)

    fun copy(sources: List<String>, targetDir: String, resolver: ConflictResolver): Operation = start(OpKind.Copy, "Copying ${count(sources)}") { op -> Runner(op, resolver).transfer(sources, targetDir, move = false) }

    fun move(sources: List<String>, targetDir: String, resolver: ConflictResolver): Operation = start(OpKind.Move, "Moving ${count(sources)}") { op -> Runner(op, resolver).transfer(sources, targetDir, move = true) }

    fun delete(paths: List<String>): Operation = start(OpKind.Delete, "Deleting ${count(paths)}") { op -> Runner(op, null).delete(paths) }

    /** A job that is not a copy, move or delete (extract, compress): [body] runs on the IO dispatcher, reports through [Work], and ends the operation by returning. */
    fun run(kind: OpKind, title: String, body: (Work) -> Unit): Operation = start(kind, title) { op -> Work(op, clock).also { body(it) }.finish() }

    private fun count(paths: List<String>) = if (paths.size == 1) Paths.name(paths[0]) else "${paths.size} items"

    private fun start(kind: OpKind, title: String, body: suspend (Operation) -> Unit): Operation {
        val op = Operation(ids.getAndIncrement(), kind, title)
        op.job = scope.launch(io) {
            try {
                body(op)
            } catch (e: CancellationException) {
                withContext(NonCancellable) { op.finish(op.progress.value.copy(state = OpState.Cancelled, bytesPerSecond = 0, etaSeconds = null)) }
                throw e
            } catch (e: Throwable) {
                op.finish(op.progress.value.copy(state = OpState.Failed, problems = op.progress.value.problems + Problem("", e.message ?: e.toString())))
            }
        }
        // A cancel can arrive before the body ever starts; then nothing above runs, and this still ends the operation.
        op.job!!.invokeOnCompletion { cause ->
            if (!op.progress.value.finished) {
                val state = if (cause is CancellationException) OpState.Cancelled else OpState.Failed
                op.finish(op.progress.value.copy(state = state, bytesPerSecond = 0, etaSeconds = null))
            }
        }
        return op
    }

    private inner class Runner(private val op: Operation, private val resolver: ConflictResolver?) {
        private var forAll: ConflictPolicy? = null
        private val meter = SpeedMeter(clock)
        private var bytesDone = 0L
        private var bytesTotal = 0L
        private var filesDone = 0
        private var filesTotal = 0
        private var lastPublish = 0L
        private var current = ""
        private val problems = mutableListOf<Problem>()
        private val sizes = HashMap<String, Pair<Long, Int>>()

        private fun publish(force: Boolean = false, state: OpState = OpState.Running) {
            val now = clock()
            if (!force && now - lastPublish < 100) return
            lastPublish = now
            val speed = meter.update(bytesDone)
            op.update { p -> p.copy(state = if (p.state == OpState.Paused && state == OpState.Running) p.state else state, bytesDone = bytesDone, bytesTotal = bytesTotal,
                filesDone = filesDone, filesTotal = filesTotal, current = current, bytesPerSecond = speed, etaSeconds = meter.etaSeconds(bytesTotal - bytesDone), problems = problems.toList()) }
        }

        private fun problem(path: String, e: Throwable) { problems += Problem(path, e.message ?: e.toString()) }

        private fun finishNormally() {
            val state = if (problems.isNotEmpty() && filesDone == 0 && bytesDone == 0L) OpState.Failed else OpState.Done
            lastPublish = 0
            publish(force = true, state = state)
            op.finish(op.progress.value.copy(state = state, bytesPerSecond = 0, etaSeconds = null))
        }

        /** Size and file count of a subtree, remembered for folders so a rename can account for it at once. */
        private fun measure(e: FileEntry): Pair<Long, Int> {
            if (!e.isDirectory) return e.size to 1
            sizes[e.path]?.let { return it }
            var bytes = 0L; var files = 0
            for (c in fs.list(e.path)) { val (b, f) = measure(c); bytes += b; files += f }
            return (bytes to files).also { sizes[e.path] = it }
        }

        suspend fun transfer(sources: List<String>, targetDir: String, move: Boolean) {
            val target = Paths.normalize(targetDir)
            val entries = mutableListOf<FileEntry>()
            for (s in sources) {
                try {
                    val e = fs.stat(s) ?: throw FsException(FsError.NotFound, "Not found: $s")
                    if (e.isDirectory && (target == e.path || Paths.isInside(target, e.path))) throw FsException(FsError.Io, "Cannot put a folder into itself: ${e.name}")
                    val (b, f) = measure(e)
                    bytesTotal += b; filesTotal += f
                    entries += e
                } catch (e: FsException) { problem(s, e) }
            }
            publish(force = true)
            if (!fs.stat(target).let { it != null && it.isDirectory }) { problem(target, FsException(FsError.NotFound, "The destination folder does not exist")); finishNormally(); return }
            for (e in entries) {
                op.checkpoint()
                try { node(e, target, move) } catch (x: FsException) { problem(e.path, x) }
            }
            finishNormally()
        }

        private suspend fun node(entry: FileEntry, dstDir: String, move: Boolean) {
            op.checkpoint()
            var name = entry.name
            var dst = Paths.join(dstDir, name)
            if (move && dst == entry.path) { account(entry); return } // moving onto itself: nothing to do
            var existing = fs.stat(dst)
            var replace = false
            if (existing != null && dst == entry.path) {
                // Copying a file into its own folder: the only sensible answer is a numbered copy.
                name = Conflicts.uniqueName(name, fs.list(dstDir).map { it.name }.toSet()); dst = Paths.join(dstDir, name); existing = null
            }
            if (existing != null && !(entry.isDirectory && existing.isDirectory)) {
                when (resolve(entry, existing)) {
                    ConflictPolicy.Skip -> { account(entry); return }
                    ConflictPolicy.KeepBoth -> { name = Conflicts.uniqueName(name, fs.list(dstDir).map { it.name }.toSet()); dst = Paths.join(dstDir, name); existing = null }
                    ConflictPolicy.Replace -> replace = true
                }
            }
            if (move && existing == null) {
                // The same volume makes this a rename, however big the folder is.
                try { fs.rename(entry.path, dst); account(entry); return } catch (e: FsException) { if (e.error != FsError.CrossVolume) throw e }
            }
            if (entry.isDirectory) {
                if (existing == null || replace) { if (replace && existing != null) fs.delete(dst, recursive = true); fs.mkdir(dst) }
                for (child in fs.list(entry.path).sortedBy { it.name }) {
                    op.checkpoint()
                    try { node(child, dst, move) } catch (x: FsException) { problem(child.path, x) }
                }
                if (move) runCatching { if (fs.list(entry.path).isEmpty()) fs.delete(entry.path) }
            } else {
                copyFile(entry, dst, replace)
                if (move) fs.delete(entry.path)
            }
        }

        /** Counts a whole entry as done without moving a byte: a rename, or a skip. */
        private fun account(e: FileEntry) { val (b, f) = measure(e); bytesDone += b; filesDone += f; publish() }

        private suspend fun resolve(source: FileEntry, existing: FileEntry): ConflictPolicy {
            forAll?.let { return it }
            val r = checkNotNull(resolver) { "No conflict resolver" }.resolve(Conflict(source, existing))
            if (r.cancel) throw CancellationException("Cancelled at a conflict")
            if (r.forAll) forAll = r.policy
            return r.policy
        }

        private suspend fun copyFile(entry: FileEntry, dst: String, replace: Boolean) {
            val dir = Paths.parent(dst)!!
            val temp = Paths.join(dir, ".${Paths.name(dst)}.part")
            current = entry.name
            publish(force = true)
            var read = 0L
            try {
                fs.openRead(entry.path).use { input ->
                    fs.openWrite(temp).use { output ->
                        val buffer = ByteArray(bufferSize)
                        while (true) {
                            op.checkpoint()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            read += n; bytesDone += n
                            publish()
                        }
                    }
                }
                val written = fs.stat(temp)?.size ?: -1
                if (written != read || read != entry.size) throw FsException(FsError.Io, "${entry.name} changed or was cut short: read $read of ${entry.size}, wrote $written")
                if (replace && fs.stat(dst) != null) fs.delete(dst, recursive = true)
                fs.rename(temp, dst)
                filesDone++
            } catch (t: Throwable) {
                bytesDone -= read
                withContext(NonCancellable) { runCatching { if (fs.stat(temp) != null) fs.delete(temp) } }
                throw t
            }
        }

        suspend fun delete(paths: List<String>) {
            val entries = mutableListOf<FileEntry>()
            for (p in paths) {
                try { val e = fs.stat(p) ?: throw FsException(FsError.NotFound, "Not found: $p"); val (b, f) = measure(e); bytesTotal += b; filesTotal += f; entries += e } catch (e: FsException) { problem(p, e) }
            }
            publish(force = true)
            for (e in entries) { op.checkpoint(); try { remove(e) } catch (x: FsException) { problem(e.path, x) } }
            finishNormally()
        }

        private suspend fun remove(e: FileEntry) {
            op.checkpoint()
            current = e.name
            if (e.isDirectory && !e.isSymlink) {
                for (c in fs.list(e.path)) try { remove(c) } catch (x: FsException) { problem(c.path, x) }
                fs.delete(e.path)
            } else { fs.delete(e.path); bytesDone += e.size; filesDone++ }
            publish()
        }
    }
}
