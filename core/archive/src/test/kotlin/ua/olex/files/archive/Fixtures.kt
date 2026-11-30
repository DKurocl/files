package ua.olex.files.archive

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import org.json.JSONObject

/** The checked-in fixtures (testdata/archives) and what every one of them must contain. */
object Fixtures {
    val dir = File("../../testdata/archives").canonicalFile
    private val json = JSONObject(File(dir, "expected.json").readText())
    val password: String = json.getString("password")
    val files: Map<String, Pair<Long, String>> = json.getJSONObject("files").let { o -> o.keys().asSequence().associateWith { o.getJSONObject(it).let { f -> f.getLong("size") to f.getString("sha256") } } }
    val dirs: Set<String> = json.getJSONArray("dirs").let { a -> (0 until a.length()).map(a::getString).toSet() }

    fun file(name: String) = File(dir, name).also { check(it.isFile) { "missing fixture $name" } }

    fun sha256(stream: InputStream): String {
        val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(8192)
        while (true) { val n = stream.read(b); if (n < 0) break; d.update(b, 0, n) }
        return d.digest().joinToString("") { "%02x".format(it) }
    }
}
