package ua.olex.files.archive

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** RAR is read by native libarchive, so it is proven here, on a device, against the same expectations the JVM tests use. */
class RarDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().context
    private lateinit var work: File
    private val expected = JSONObject(context.assets.open("expected.json").use { it.readBytes().decodeToString() })
    private val files = expected.getJSONObject("files")
    private val dirs = expected.getJSONArray("dirs").let { a -> (0 until a.length()).map(a::getString).toSet() }

    @Before fun setUp() { work = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "rar-test").also { it.deleteRecursively(); it.mkdirs() } }
    @After fun tearDown() { work.deleteRecursively() }

    private fun fixture(name: String) = File(work, name).also { f -> context.assets.open(name).use { i -> f.outputStream().use { o -> i.copyTo(o) } } }

    private fun sha256(stream: InputStream): String {
        val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(8192)
        while (true) { val n = stream.read(b); if (n < 0) break; d.update(b, 0, n) }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    private fun assertWholeTree(name: String) {
        Archives.open(fixture(name), File(work, "tmp")).use { reader ->
            assertEquals(ArchiveFormat.Rar, reader.format)
            val listed = reader.entries
            assertEquals("$name files", files.keys().asSequence().toSet(), listed.filter { !it.isDirectory }.map { it.path }.toSet())
            assertEquals("$name folders", dirs, listed.filter { it.isDirectory }.map { it.path }.toSet())
            for (e in listed.filter { !it.isDirectory }) assertEquals("$name size of ${e.path}", files.getJSONObject(e.path).getLong("size"), e.size)
            val seen = HashSet<String>()
            for (e in listed) { val parent = e.path.substringBeforeLast('/', ""); assertTrue("${e.path} before its parent", parent.isEmpty() || parent in seen); seen += e.path }
            val digests = HashMap<String, String>()
            reader.read { e, data -> if (!e.isDirectory) digests[e.path] = sha256(data) }
            assertEquals("$name content", files.keys().asSequence().associateWith { files.getJSONObject(it).getString("sha256") }, digests)
            assertTrue("temporary entries are cleaned up", File(work, "tmp").list().orEmpty().isEmpty())
        }
    }

    @Test fun rar4Compressed() = assertWholeTree("rar4.rar")
    @Test fun rar4Stored() = assertWholeTree("rar4-stored.rar")
    @Test fun rar5Compressed() = assertWholeTree("rar5.rar")
    @Test fun rar5Stored() = assertWholeTree("rar5-stored.rar")

    @Test fun readingOnlyNamedEntries() {
        Archives.open(fixture("rar5.rar"), File(work, "tmp")).use { r ->
            val got = mutableListOf<String>()
            r.read(setOf("readme.txt", "docs/note.txt")) { e, d -> got += e.path; d.readBytes() }
            assertEquals(setOf("readme.txt", "docs/note.txt"), got.toSet()); assertEquals(2, got.size)
        }
    }
}
