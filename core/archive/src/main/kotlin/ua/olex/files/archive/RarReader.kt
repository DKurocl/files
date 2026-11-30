package ua.olex.files.archive

import java.nio.ByteBuffer
import java.io.File
import java.io.IOException
import java.io.InputStream
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry as NativeEntry
import me.zhanghai.android.libarchive.ArchiveException

/**
 * RAR 4 and RAR 5 through libarchive (native, so this runs on a device only). libarchive cannot open
 * the encrypted ones; that is said plainly instead of listing garbage. It reads forward only, and the
 * data of the entry being visited streams straight out of the library.
 */
internal class RarReader(private val file: File) : ArchiveReader {
    override val format = ArchiveFormat.Rar
    override val entries: List<ArchiveEntry>
    override val needsPassword = false

    private inline fun <T> session(block: (Long) -> T): T {
        val a = try { Archive.readNew() } catch (e: ArchiveException) { throw IOException(e.message, e) }
        try {
            // Names in RAR 4 are UTF-16; without this libarchive converts them to the C locale of the process and fails on anything but ASCII.
            Archive.setCharset(a, "UTF-8".toByteArray(Charsets.UTF_8))
            Archive.readSupportFilterAll(a)
            Archive.readSupportFormatRar(a)
            Archive.readSupportFormatRar5(a)
            Archive.readOpenFileName(a, file.path.toByteArray(Charsets.UTF_8), 64L * 1024)
            return block(a)
        } catch (e: ArchiveException) {
            throw UnsupportedArchive(e.message ?: "Damaged RAR file")
        } finally {
            try { Archive.readClose(a) } catch (_: ArchiveException) {}
            try { Archive.readFree(a) } catch (_: ArchiveException) {}
        }
    }

    private fun nameOf(entry: Long): String? {
        val utf8 = NativeEntry.pathnameUtf8(entry)
        return ArchivePaths.clean(utf8 ?: String(NativeEntry.pathname(entry) ?: return null, Charsets.UTF_8))
    }

    init {
        val listed = mutableListOf<ArchiveEntry>()
        session { a ->
            while (true) {
                val entry = Archive.readNextHeader(a)
                if (entry == 0L) break
                val path = nameOf(entry)
                val type = NativeEntry.filetype(entry) and NativeEntry.AE_IFMT
                val dir = type == NativeEntry.AE_IFDIR
                if (path != null && (dir || type == NativeEntry.AE_IFREG)) {
                    if (NativeEntry.isDataEncrypted(entry)) throw UnsupportedArchive("Encrypted RAR archives cannot be opened")
                    listed += ArchiveEntry(path, dir, if (dir) 0 else NativeEntry.size(entry), if (NativeEntry.mtimeIsSet(entry)) NativeEntry.mtime(entry) * 1000 else 0)
                }
                Archive.readDataSkip(a)
            }
        }
        entries = ArchivePaths.withParents(listed)
    }

    override fun read(only: Set<String>?, visit: (ArchiveEntry, InputStream) -> Unit) {
        val byPath = entries.associateBy { it.path }
        val done = HashSet<String>()
        session { a ->
            while (true) {
                val entry = Archive.readNextHeader(a)
                if (entry == 0L) break
                val path = nameOf(entry)
                val e = path?.let(byPath::get)
                if (e == null || (only != null && e.path !in only)) { Archive.readDataSkip(a); continue }
                done += e.path
                if (e.isDirectory) { visit(e, EMPTY); continue }
                visit(e, EntryStream(a))
            }
        }
        for (e in entries) if (e.isDirectory && e.path !in done && (only == null || e.path in only)) visit(e, EMPTY)
    }

    override fun close() {}

    /** The data of the entry libarchive is positioned on, read in 64 KB blocks. */
    private class EntryStream(private val archive: Long) : InputStream() {
        private val block = ByteBuffer.allocateDirect(64 * 1024)
        private var ended = false

        init { block.limit(0) }

        private fun fill(): Boolean {
            if (block.hasRemaining()) return true
            if (ended) return false
            block.clear()
            try { Archive.readData(archive, block) } catch (e: ArchiveException) { throw UnsupportedArchive(e.message ?: "Damaged RAR file") }
            block.flip()
            if (!block.hasRemaining()) { ended = true; return false }
            return true
        }

        override fun read(): Int = if (fill()) block.get().toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!fill()) return -1
            val n = minOf(len, block.remaining())
            block.get(b, off, n)
            return n
        }
    }
}
