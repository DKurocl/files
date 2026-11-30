package ua.olex.files.archive

import java.io.File
import java.io.IOException
import java.io.InputStream
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod

/** 7z through commons-compress. A header-encrypted archive cannot even be listed without its password. */
internal class SevenZReader(file: File, private val password: CharArray?) : ArchiveReader {
    override val format = ArchiveFormat.SevenZ
    private val sevenZ: SevenZFile
    private val raw: Map<String, SevenZArchiveEntry>
    override val entries: List<ArchiveEntry>
    override val needsPassword: Boolean

    init {
        sevenZ = try {
            SevenZFile.builder().setFile(file).also { if (password != null) it.setPassword(password.copyOf()) }.get()
        } catch (e: PasswordRequiredException) { throw PasswordRequired() }
        catch (e: IOException) { throw if (password != null) WrongPassword() else UnsupportedArchive(e.message ?: "Damaged 7z file") }
        val found = LinkedHashMap<String, SevenZArchiveEntry>()
        for (e in sevenZ.entries) { val path = ArchivePaths.clean(e.name) ?: continue; found[path] = e }
        raw = found
        // Whether the data is protected is only known once a stream is built (entries do not say before that), so ask the first one.
        val first = found.values.firstOrNull { it.hasStream() && !it.isDirectory }
        var protected = false
        if (first != null) {
            try {
                sevenZ.getInputStream(first).use { s ->
                    // With a password, read the start of it: a wrong key makes LZMA2 or the checksum fail within the first block.
                    if (password != null) { val b = ByteArray(1 shl 20); var left = b.size; while (left > 0) { val n = s.read(b, 0, left); if (n < 0) break; left -= n } }
                }
                protected = first.contentMethods?.any { it.method == SevenZMethod.AES256SHA256 } == true
            } catch (e: PasswordRequiredException) { throw PasswordRequired() }
            catch (e: IOException) { throw if (password != null) WrongPassword() else UnsupportedArchive(e.message ?: "Damaged 7z file") }
        }
        val listed = found.map { (path, e) ->
            ArchiveEntry(path, e.isDirectory, if (e.isDirectory) 0 else e.size, if (e.hasLastModifiedDate) e.lastModifiedTime.toMillis() else 0, protected && e.hasStream() && !e.isDirectory)
        }
        entries = ArchivePaths.withParents(listed)
        needsPassword = protected
    }

    private fun stream(entry: SevenZArchiveEntry): InputStream = sevenZ.getInputStream(entry)

    override fun read(only: Set<String>?, visit: (ArchiveEntry, InputStream) -> Unit) {
        for (e in entries) {
            if (only != null && e.path !in only) continue
            val entry = raw[e.path]
            if (e.isDirectory || entry == null || !entry.hasStream()) { visit(e, EMPTY); continue }
            if (e.encrypted && password == null) throw PasswordRequired()
            try { stream(entry).use { visit(e, ShieldedStream(it)) } } catch (x: PasswordRequiredException) { throw PasswordRequired() }
        }
    }

    override fun close() { sevenZ.close() }
}
