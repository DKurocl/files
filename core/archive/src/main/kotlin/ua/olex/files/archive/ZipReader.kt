package ua.olex.files.archive

import java.io.File
import java.io.IOException
import java.io.InputStream
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.FileHeader

/** ZIP with the old and the AES password schemes, through zip4j. The listing needs no password; the data does. */
internal class ZipReader(file: File, password: CharArray?) : ArchiveReader {
    override val format = ArchiveFormat.Zip
    private val zip = ZipFile(file, password?.copyOf())
    private val headers: Map<String, FileHeader>
    override val entries: List<ArchiveEntry>
    override val needsPassword: Boolean

    init {
        zip.charset = Charsets.UTF_8
        val found = LinkedHashMap<String, FileHeader>()
        val listed = mutableListOf<ArchiveEntry>()
        try {
            for (h in zip.fileHeaders) {
                val path = ArchivePaths.clean(h.fileName) ?: continue
                found[path] = h
                listed += ArchiveEntry(path, h.isDirectory, if (h.isDirectory) 0 else h.uncompressedSize, h.lastModifiedTimeEpoch, h.isEncrypted && !h.isDirectory)
            }
        } catch (e: ZipException) { throw UnsupportedArchive(e.message ?: "Damaged ZIP file") }
        headers = found
        entries = ArchivePaths.withParents(listed)
        needsPassword = listed.any { it.encrypted && it.size != 0L }
        if (needsPassword) {
            if (password == null) { /* listing is fine, the data will ask */ } else verify(password, listed)
        }
    }

    /** Reads the smallest protected file through to its checksum, so a wrong password is told at once and not on the first extraction. */
    private fun verify(password: CharArray, listed: List<ArchiveEntry>) {
        val probe = listed.filter { it.encrypted && it.size > 0 }.minByOrNull { it.size } ?: return
        try {
            zip.getInputStream(headers.getValue(probe.path)).use { it.readBytes() }
        } catch (e: ZipException) { throw if (e.type == ZipException.Type.WRONG_PASSWORD) WrongPassword() else UnsupportedArchive(e.message ?: "Damaged ZIP file") }
        catch (e: IOException) { throw WrongPassword() }
    }

    override fun read(only: Set<String>?, visit: (ArchiveEntry, InputStream) -> Unit) {
        for (e in entries) {
            if (only != null && e.path !in only) continue
            val header = headers[e.path]
            if (e.isDirectory || header == null) { visit(e, EMPTY); continue }
            if (e.encrypted && !zipHasPassword()) throw PasswordRequired()
            try {
                zip.getInputStream(header).use { visit(e, ShieldedStream(it)) }
            } catch (x: ZipException) {
                throw if (x.type == ZipException.Type.WRONG_PASSWORD) WrongPassword() else IOException(x.message, x)
            }
        }
    }

    private fun zipHasPassword(): Boolean = zip.isEncrypted && passwordGiven
    private val passwordGiven = password != null

    override fun close() { zip.close() }
}
