package ua.olex.files.model

import java.io.InputStream
import java.security.MessageDigest

object Hashes {
    /** Lower-case hex digest of everything [input] yields, read in 64 KB blocks. [algorithm] is "MD5" or "SHA-256". */
    fun hex(input: InputStream, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm)
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
