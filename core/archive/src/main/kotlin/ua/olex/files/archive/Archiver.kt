package ua.olex.files.archive

import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.model.ConflictPolicy
import ua.olex.files.model.Conflicts
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths
import ua.olex.files.ops.Conflict
import ua.olex.files.ops.ConflictResolver
import ua.olex.files.ops.OpKind
import ua.olex.files.ops.Operation
import ua.olex.files.ops.OperationEngine
import ua.olex.files.ops.Work

/** Counts bytes as they are read and gives the operation its pause and cancel points. */
private class Metered(inner: InputStream, private val work: Work) : FilterInputStream(inner) {
    override fun read(): Int { val b = super.read(); if (b >= 0) work.advance(1); return b }
    override fun read(b: ByteArray, off: Int, len: Int): Int { val n = super.read(b, off, len); if (n > 0) work.advance(n.toLong()); return n }
}

object Archiver {
    private const val BUFFER = 256 * 1024

    /**
     * Packs [sources] (files and folders of [fs]) into [target], a local file that must not exist yet.
     * The archive is written under a ".part" name and renamed when complete, so a cancel leaves nothing.
     */
    fun compress(engine: OperationEngine, fs: FileSystem, sources: List<String>, target: File, format: ArchiveFormat, password: CharArray? = null): Operation =
        engine.run(OpKind.Compress, "Compressing ${if (sources.size == 1) Paths.name(sources[0]) else "${sources.size} items"}") { work ->
            val part = File(target.parentFile, ".${target.name}.part")
            var done = false
            try {
                val roots = sources.mapNotNull { s -> fs.stat(s)?.also { } ?: null.also { work.problem(s, FsException(FsError.NotFound, "Not found: $s")) } }
                var bytes = 0L; var count = 0
                fun measure(e: FileEntry) { if (e.isDirectory) fs.list(e.path).forEach(::measure) else { bytes += e.size; count++ } }
                roots.forEach(::measure)
                work.totals(bytes, count)
                ArchiveWriters.create(format, part, password).use { sink ->
                    fun add(e: FileEntry, path: String) {
                        work.checkpoint()
                        if (e.isDirectory) {
                            sink.addDirectory(path, e.modified)
                            for (c in fs.list(e.path)) add(c, "$path/${c.name}")
                        } else {
                            work.current(e.name)
                            try {
                                fs.openRead(e.path).use { sink.addFile(path, e.size, e.modified, Metered(it, work)) }
                                work.fileDone()
                            } catch (x: CancellationException) { throw x }
                            catch (x: java.io.IOException) { work.problem(e.path, x); throw x }
                        }
                    }
                    for (r in roots) add(r, r.name)
                }
                if (work.failed) throw FsException(FsError.Io, "Some files could not be packed")
                if (target.exists()) throw FsException(FsError.AlreadyExists, "${target.name} already exists")
                if (!part.renameTo(target)) throw FsException(FsError.Io, "Could not finish ${target.name}")
                done = true
            } finally {
                if (!done) part.delete()
            }
        }

    /**
     * Unpacks [archive] into [targetDir] of [fs]. [only] limits it to those archive paths (a folder takes
     * everything under it); [baseFolder] is the archive folder being looked at, so a selection inside
     * "docs/deep" lands as "deep/..." and not "docs/deep/...". A taken name asks [resolver].
     */
    fun extract(engine: OperationEngine, fs: FileSystem, archive: File, tempDir: File, password: CharArray?, only: Set<String>?, baseFolder: String,
                targetDir: String, resolver: ConflictResolver): Operation =
        engine.run(OpKind.Extract, "Extracting ${archive.name}") { work ->
            Archives.open(archive, tempDir, password).use { reader ->
                val chosen = reader.entries.filter { e -> only == null || only.any { s -> e.path == s || e.path.startsWith("$s/") } }
                val base = baseFolder.trim('/')
                fun relative(path: String): String? = when {
                    base.isEmpty() -> path
                    path == base -> null
                    path.startsWith("$base/") -> path.removePrefix("$base/")
                    else -> path.substringAfterLast('/')
                }
                work.totals(chosen.filter { !it.isDirectory && it.size > 0 }.sumOf { it.size }, chosen.count { !it.isDirectory })
                val target = Paths.normalize(targetDir)
                var forAll: ConflictPolicy? = null
                val renamed = HashMap<String, String>() // a folder that had to be numbered: its children follow it
                fun place(rel: String): String {
                    // A renamed or skipped ancestor decides where the children go.
                    val parts = rel.split('/')
                    for (i in parts.indices) {
                        val prefix = parts.take(i + 1).joinToString("/")
                        renamed[prefix]?.let { return Paths.normalize(target + "/" + renamed.getValue(prefix) + parts.drop(i + 1).joinToString("") { "/$it" }) }
                    }
                    return Paths.normalize("$target/$rel")
                }
                reader.read(chosen.map { it.path }.toSet()) { e, data ->
                    work.checkpoint()
                    val rel = relative(e.path) ?: return@read
                    val dst = place(rel)
                    work.current(e.name)
                    try {
                        if (e.isDirectory) {
                            val existing = fs.stat(dst)
                            if (existing != null && !existing.isDirectory) {
                                // A file is in the way of a folder: keep both by numbering the folder.
                                val numbered = Conflicts.uniqueName(Paths.name(dst), fs.list(Paths.parent(dst)!!).map { it.name }.toSet())
                                renamed[rel] = (rel.substringBeforeLast('/', "") + "/" + numbered).trimStart('/')
                                fs.mkdirs(Paths.join(Paths.parent(dst)!!, numbered))
                            } else fs.mkdirs(dst)
                            return@read
                        }
                        fs.mkdirs(Paths.parent(dst)!!)
                        var out = dst
                        val existing = fs.stat(dst)
                        var replace = false
                        if (existing != null) {
                            val policy = forAll ?: run {
                                val answer = work.ask { resolver.resolve(Conflict(FileEntry(e.path, false, e.size, e.modified), existing)) }
                                if (answer.cancel) throw CancellationException("Stopped by the owner")
                                if (answer.forAll) forAll = answer.policy
                                answer.policy
                            }
                            when (policy) {
                                ConflictPolicy.Skip -> { work.advance(maxOf(e.size, 0)); work.fileDone(); return@read }
                                ConflictPolicy.KeepBoth -> out = Paths.join(Paths.parent(dst)!!, Conflicts.uniqueName(Paths.name(dst), fs.list(Paths.parent(dst)!!).map { it.name }.toSet()))
                                ConflictPolicy.Replace -> replace = true
                            }
                        }
                        val temp = Paths.join(Paths.parent(out)!!, ".${Paths.name(out)}.part")
                        var written = 0L
                        try {
                            fs.openWrite(temp).use { o ->
                                val buffer = ByteArray(BUFFER)
                                while (true) { val n = data.read(buffer); if (n < 0) break; o.write(buffer, 0, n); written += n; work.advance(n.toLong()) }
                            }
                            if (e.size >= 0 && written != e.size) throw FsException(FsError.Io, "${e.name} is damaged: read $written of ${e.size} bytes")
                            if (replace && fs.stat(out) != null) fs.delete(out, recursive = true)
                            fs.rename(temp, out)
                            work.fileDone()
                        } catch (t: Throwable) {
                            runCatching { if (fs.stat(temp) != null) fs.delete(temp) }
                            throw t
                        }
                    } catch (x: CancellationException) { throw x }
                    catch (x: PasswordRequired) { throw x }
                    catch (x: WrongPassword) { throw x }
                    catch (x: java.io.IOException) { work.problem(e.path, x) }
                }
            }
        }
}
