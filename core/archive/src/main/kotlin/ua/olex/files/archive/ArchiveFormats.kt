package ua.olex.files.archive

import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.tukaani.xz.XZInputStream

object ArchiveFormats {
    private fun starts(b: ByteArray, n: Int, vararg sig: Int) = n >= sig.size && sig.indices.all { b[it].toInt() and 0xFF == sig[it] }

    /** What [file] is, by its first bytes (a compressed stream is opened to tell a tar from a single file). Null when it is not an archive. */
    fun detect(file: File): ArchiveFormat? {
        val head = ByteArray(16)
        val n = try { file.inputStream().use { it.read(head) } } catch (_: java.io.IOException) { return null }
        return when {
            starts(head, n, 'P'.code, 'K'.code, 3, 4) || starts(head, n, 'P'.code, 'K'.code, 5, 6) -> ArchiveFormat.Zip
            starts(head, n, '7'.code, 'z'.code, 0xBC, 0xAF, 0x27, 0x1C) -> ArchiveFormat.SevenZ
            starts(head, n, 'R'.code, 'a'.code, 'r'.code, '!'.code, 0x1A, 0x07) -> ArchiveFormat.Rar
            starts(head, n, 0x1F, 0x8B) -> if (isTar(file) { GZIPInputStream(it) }) ArchiveFormat.TarGz else ArchiveFormat.Gz
            starts(head, n, 0xFD, '7'.code, 'z'.code, 'X'.code, 'Z'.code, 0) -> if (isTar(file) { XZInputStream(it) }) ArchiveFormat.TarXz else ArchiveFormat.Xz
            starts(head, n, 'B'.code, 'Z'.code, 'h'.code) -> if (isTar(file) { BZip2CompressorInputStream(it) }) ArchiveFormat.TarBz2 else ArchiveFormat.Bz2
            isTarHeader(file) -> ArchiveFormat.Tar
            else -> null
        }
    }

    private fun isTar(file: File, wrap: (InputStream) -> InputStream): Boolean = try {
        file.inputStream().buffered().use { raw -> wrap(raw).use { hasUstar(it) } }
    } catch (_: java.io.IOException) { false }

    private fun isTarHeader(file: File): Boolean = try { file.inputStream().use { hasUstar(it) } } catch (_: java.io.IOException) { false }

    private fun hasUstar(input: InputStream): Boolean {
        val block = ByteArray(512)
        var read = 0
        while (read < block.size) { val r = input.read(block, read, block.size - read); if (r < 0) break; read += r }
        return read == block.size && String(block, 257, 5, Charsets.ISO_8859_1) == "ustar"
    }

    /** The name a single compressed file has inside: "note.txt.gz" is "note.txt". */
    fun innerName(file: File, format: ArchiveFormat): String {
        val ext = "." + format.extension
        return file.name.takeIf { it.endsWith(ext, ignoreCase = true) && it.length > ext.length }?.dropLast(ext.length) ?: (file.name + ".out")
    }
}
