package ua.olex.files.archive

import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Date
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream

/** Where an archive is written: folders and files, one after the other. [addFile] reads [data] to its end. */
interface ArchiveSink : Closeable {
    fun addDirectory(path: String, modified: Long)
    fun addFile(path: String, size: Long, modified: Long, data: InputStream)
}

object ArchiveWriters {
    /** Starts a new archive in [file]. [password] applies to ZIP (AES-256) and 7z; other formats refuse one. */
    fun create(format: ArchiveFormat, file: File, password: CharArray? = null): ArchiveSink {
        require(format.writable) { "${format.label} cannot be written" }
        require(password == null || format.supportsPassword) { "${format.label} has no password" }
        return when (format) {
            ArchiveFormat.Zip -> ZipSink(file, password)
            ArchiveFormat.SevenZ -> SevenZSink(file, password)
            else -> TarSink(file, format)
        }
    }
}

private class ZipSink(file: File, private val password: CharArray?) : ArchiveSink {
    private val out = ZipOutputStream(file.outputStream().buffered(64 * 1024), password?.copyOf())

    private fun parameters(name: String, size: Long, modified: Long, encrypt: Boolean) = ZipParameters().apply {
        compressionMethod = CompressionMethod.DEFLATE
        fileNameInZip = name
        lastModifiedFileTime = modified
        if (size >= 0) entrySize = size
        if (encrypt && password != null) { isEncryptFiles = true; encryptionMethod = EncryptionMethod.AES; aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256 }
    }

    override fun addDirectory(path: String, modified: Long) {
        out.putNextEntry(parameters("$path/", 0, modified, encrypt = false)); out.closeEntry()
    }

    override fun addFile(path: String, size: Long, modified: Long, data: InputStream) {
        out.putNextEntry(parameters(path, size, modified, encrypt = true))
        data.copyTo(out, 64 * 1024)
        out.closeEntry()
    }

    override fun close() { out.close() }
}

private class SevenZSink(file: File, password: CharArray?) : ArchiveSink {
    private val out = if (password != null) SevenZOutputFile(file, password.copyOf()) else SevenZOutputFile(file)

    override fun addDirectory(path: String, modified: Long) {
        val e = SevenZArchiveEntry().apply { name = path; isDirectory = true; setHasStream(false); if (modified > 0) lastModifiedDate = Date(modified) }
        out.putArchiveEntry(e); out.closeArchiveEntry()
    }

    override fun addFile(path: String, size: Long, modified: Long, data: InputStream) {
        val e = SevenZArchiveEntry().apply { name = path; isDirectory = false; setHasStream(size != 0L); this.size = size; if (modified > 0) lastModifiedDate = Date(modified) }
        out.putArchiveEntry(e)
        val buffer = ByteArray(64 * 1024)
        while (true) { val n = data.read(buffer); if (n < 0) break; out.write(buffer, 0, n) }
        out.closeArchiveEntry()
    }

    override fun close() { out.close() }
}

private class TarSink(file: File, format: ArchiveFormat) : ArchiveSink {
    private val tar: TarArchiveOutputStream

    init {
        val raw: OutputStream = file.outputStream().buffered(64 * 1024)
        val stream: OutputStream = when (format) {
            ArchiveFormat.TarGz -> java.util.zip.GZIPOutputStream(raw, 64 * 1024)
            ArchiveFormat.TarXz -> XZOutputStream(raw, LZMA2Options(6))
            ArchiveFormat.TarBz2 -> BZip2CompressorOutputStream(raw)
            else -> raw
        }
        tar = TarArchiveOutputStream(stream, "UTF-8").apply {
            setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
        }
    }

    override fun addDirectory(path: String, modified: Long) {
        val e = TarArchiveEntry("$path/").apply { if (modified > 0) modTime = Date(modified) }
        tar.putArchiveEntry(e); tar.closeArchiveEntry()
    }

    override fun addFile(path: String, size: Long, modified: Long, data: InputStream) {
        val e = TarArchiveEntry(path).apply { this.size = size; if (modified > 0) modTime = Date(modified) }
        tar.putArchiveEntry(e)
        data.copyTo(tar, 64 * 1024)
        tar.closeArchiveEntry()
    }

    override fun close() { tar.close() }
}
