package ua.olex.files.archive

import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.tukaani.xz.XZInputStream

/** tar, tar.gz, tar.xz, tar.bz2: one pass lists it, another reads what is asked for. Links and devices are not files and are left out. */
internal class TarReader(private val file: File, override val format: ArchiveFormat) : ArchiveReader {
    override val entries: List<ArchiveEntry>
    override val needsPassword = false

    private fun open(): TarArchiveInputStream {
        val raw = file.inputStream().buffered(64 * 1024)
        val stream: InputStream = try {
            when (format) {
                ArchiveFormat.TarGz -> GZIPInputStream(raw, 64 * 1024)
                ArchiveFormat.TarXz -> XZInputStream(raw)
                ArchiveFormat.TarBz2 -> BZip2CompressorInputStream(raw)
                else -> raw
            }
        } catch (e: java.io.IOException) { raw.close(); throw e }
        return TarArchiveInputStream(stream, "UTF-8")
    }

    private fun wanted(e: TarArchiveEntry) = e.isFile || e.isDirectory

    init {
        val listed = mutableListOf<ArchiveEntry>()
        try {
            open().use { tar ->
                while (true) {
                    val e = tar.nextEntry ?: break
                    if (!wanted(e)) continue
                    val path = ArchivePaths.clean(e.name) ?: continue
                    listed += ArchiveEntry(path, e.isDirectory, if (e.isDirectory) 0 else e.size, e.lastModifiedDate.time)
                }
            }
        } catch (e: java.io.IOException) { throw UnsupportedArchive(e.message ?: "Damaged archive") }
        entries = ArchivePaths.withParents(listed)
    }

    override fun read(only: Set<String>?, visit: (ArchiveEntry, InputStream) -> Unit) {
        val byPath = entries.associateBy { it.path }
        val done = HashSet<String>()
        open().use { tar ->
            while (true) {
                val e = tar.nextEntry ?: break
                if (!wanted(e)) continue
                val path = ArchivePaths.clean(e.name) ?: continue
                val entry = byPath[path] ?: continue
                if (only != null && path !in only) continue
                done += path
                visit(entry, if (entry.isDirectory) EMPTY else ShieldedStream(tar))
            }
        }
        // Folders that only a file path implies have no record in the stream; hand them over empty.
        for (e in entries) if (e.isDirectory && e.path !in done && (only == null || e.path in only)) visit(e, EMPTY)
    }

    override fun close() {}
}

/** A single compressed file (note.txt.gz): one entry, the file inside. */
internal class SingleFileReader(private val file: File, override val format: ArchiveFormat) : ArchiveReader {
    override val needsPassword = false
    private val name = ArchiveFormats.innerName(file, format)
    override val entries = listOf(ArchiveEntry(name, false, -1, file.lastModified()))

    private fun open(): InputStream {
        val raw = file.inputStream().buffered(64 * 1024)
        return try {
            when (format) {
                ArchiveFormat.Gz -> GZIPInputStream(raw, 64 * 1024)
                ArchiveFormat.Xz -> XZInputStream(raw)
                else -> BZip2CompressorInputStream(raw)
            }
        } catch (e: java.io.IOException) { raw.close(); throw e }
    }

    override fun read(only: Set<String>?, visit: (ArchiveEntry, InputStream) -> Unit) {
        if (only != null && name !in only) return
        open().use { visit(entries[0], ShieldedStream(it)) }
    }

    override fun close() {}
}
