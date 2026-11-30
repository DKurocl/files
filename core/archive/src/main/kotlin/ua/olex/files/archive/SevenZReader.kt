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
        catch (e: IOException) { throw if (password != null && looksLikeBadPassword(e)) WrongPassword() else UnsupportedArchive(e.message ?: "Damaged 7z file") }
        val found = LinkedHashMap<String, SevenZArchiveEntry>()
        val listed = mutableListOf<ArchiveEntry>()
        for (e in sevenZ.entries) {
            val path = ArchivePaths.clean(e.name) ?: continue
            found[path] = e
            val encrypted = !e.isDirectory && e.hasStream() && e.contentMethods?.any { it.method == SevenZMethod.AES256SHA256 } == true
            listed += ArchiveEntry(path, e.isDirectory, if (e.isDirectory) 0 else e.size, if (e.hasLastModifiedDate) e.lastModifiedTime.toMillis() else 0, encrypted)
        }
        raw = found
        entries = ArchivePaths.withParents(listed)
        needsPassword = listed.any { it.encrypted }
        if (needsPassword) {
            if (password == null) throw PasswordRequired()
            // The header may be plain while the data is protected: prove the password on the smallest protected file.
            val probe = listed.filter { it.encrypted && it.size > 0 }.minByOrNull { it.size }
            if (probe != null) try { stream(raw.getValue(probe.path)).readBytes() } catch (e: IOException) { throw WrongPassword() }
        }
    }

    private fun looksLikeBadPassword(e: IOException) = true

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
