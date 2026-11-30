package ua.olex.files.archive

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream

/** What an archive file is. [writable] formats can also be created by Files. */
enum class ArchiveFormat(val label: String, val extension: String, val writable: Boolean, val supportsPassword: Boolean = false) {
    Zip("ZIP", "zip", true, supportsPassword = true),
    SevenZ("7z", "7z", true, supportsPassword = true),
    Tar("TAR", "tar", true),
    TarGz("TAR.GZ", "tar.gz", true),
    TarXz("TAR.XZ", "tar.xz", true),
    TarBz2("TAR.BZ2", "tar.bz2", true),
    Rar("RAR", "rar", false),
    Gz("GZ", "gz", false),
    Xz("XZ", "xz", false),
    Bz2("BZ2", "bz2", false),
}

/** One file or folder inside an archive. [path] uses "/" and has no leading or trailing slash; [size] is -1 when the archive does not say. */
data class ArchiveEntry(val path: String, val isDirectory: Boolean, val size: Long, val modified: Long, val encrypted: Boolean = false) {
    val name: String get() = path.substringAfterLast('/')
}

/** The archive needs a password and none was given. */
class PasswordRequired(message: String = "A password is needed") : IOException(message)

/** A password was given and it is not the right one. */
class WrongPassword(message: String = "The password is wrong") : IOException(message)

/** The archive is damaged or in a variant Files cannot read. */
class UnsupportedArchive(message: String) : IOException(message)

/**
 * An opened archive. [entries] is the whole listing, parents before children, folders that are only
 * implied by a file path included. Reading is always one pass in archive order, whatever the format,
 * so a caller never depends on random access.
 */
interface ArchiveReader : Closeable {
    val format: ArchiveFormat
    val entries: List<ArchiveEntry>

    /** True when a password is needed to read the data of at least one file. */
    val needsPassword: Boolean

    /**
     * Calls [visit] with each entry named in [only] (all when null) and a stream of its data (empty for
     * folders). The stream is valid only during the call and must not be closed by [visit].
     */
    fun read(only: Set<String>? = null, visit: (ArchiveEntry, InputStream) -> Unit)
}

/** Paths in an archive can say anything; these keep what Files writes inside the folder it was asked to write in. */
object ArchivePaths {
    /** Normal form: "/" separators, no "./", no leading or trailing slash. Null for a path that leaves its folder (".." or empty). */
    fun clean(raw: String): String? {
        val parts = raw.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }

    /** Adds the folders a listing only implies (a file "a/b/c.txt" with no "a" or "a/b" entry), parents first, sorted within a folder by name. */
    fun withParents(entries: List<ArchiveEntry>): List<ArchiveEntry> {
        val byPath = LinkedHashMap<String, ArchiveEntry>()
        for (e in entries) byPath[e.path] = e
        val implied = LinkedHashMap<String, ArchiveEntry>()
        for (e in byPath.values) {
            var parent = e.path.substringBeforeLast('/', "")
            while (parent.isNotEmpty() && parent !in byPath && parent !in implied) {
                implied[parent] = ArchiveEntry(parent, true, 0, e.modified)
                parent = parent.substringBeforeLast('/', "")
            }
        }
        return (byPath.values + implied.values).sortedBy { it.path }
    }
}

/** Keeps a reader's data stream open when the visitor (or a library it calls) closes it. */
internal class ShieldedStream(private val inner: InputStream) : java.io.FilterInputStream(inner) {
    override fun close() {}
}

internal val EMPTY: InputStream = java.io.ByteArrayInputStream(ByteArray(0))

object Archives {
    /**
     * Opens [file] as an archive. [tempDir] is where a format that cannot stream (RAR) puts one entry
     * at a time while it is read. Throws [PasswordRequired] or [WrongPassword] for an encrypted one,
     * [UnsupportedArchive] for something that is not an archive.
     */
    fun open(file: File, tempDir: File, password: CharArray? = null): ArchiveReader {
        val format = ArchiveFormats.detect(file) ?: throw UnsupportedArchive("Not an archive Files can read: ${file.name}")
        return when (format) {
            ArchiveFormat.Zip -> ZipReader(file, password)
            ArchiveFormat.SevenZ -> SevenZReader(file, password)
            ArchiveFormat.Rar -> RarReader(file, tempDir)
            ArchiveFormat.Tar, ArchiveFormat.TarGz, ArchiveFormat.TarXz, ArchiveFormat.TarBz2 -> TarReader(file, format)
            ArchiveFormat.Gz, ArchiveFormat.Xz, ArchiveFormat.Bz2 -> SingleFileReader(file, format)
        }
    }
}
