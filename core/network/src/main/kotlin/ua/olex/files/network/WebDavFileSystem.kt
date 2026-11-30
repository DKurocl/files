package ua.olex.files.network

import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.w3c.dom.Element
import ua.olex.files.fs.FileSystem
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/**
 * A WebDAV server over OkHttp. [baseUrl] is the folder that "/" means ("https://host/dav/files/me").
 * Uploads are written to a temporary file and sent when the stream is closed, so a failed upload
 * never leaves a half-written file on the server.
 */
class WebDavFileSystem(
    baseUrl: String,
    private val username: String? = null,
    private val password: String? = null,
    private val tempDir: File = File(System.getProperty("java.io.tmpdir") ?: "/tmp"),
    override val id: String = "webdav",
    private val client: OkHttpClient = defaultClient(),
) : FileSystem {
    private val base = baseUrl.trimEnd('/')
    private val basePath = URI(base).rawPath.orEmpty().trimEnd('/')

    private fun url(path: String): String {
        val p = Paths.normalize(path)
        if (p == Paths.ROOT) return "$base/"
        return base + p.split('/').filter { it.isNotEmpty() }.joinToString("") { "/" + encode(it) }
    }

    private fun encode(segment: String) = URLEncoder.encode(segment, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")

    private fun request(method: String, path: String, body: RequestBody? = null, headers: Map<String, String> = emptyMap(), urlOverride: String? = null): Request {
        val b = Request.Builder().url(urlOverride ?: url(path)).method(method, body)
        if (username != null) b.header("Authorization", Credentials.basic(username, password.orEmpty(), Charsets.UTF_8))
        for ((k, v) in headers) b.header(k, v)
        return b.build()
    }

    private fun fail(code: Int, path: String, what: String): Nothing = throw FsException(when (code) {
        401, 403 -> FsError.PermissionDenied
        404, 410 -> FsError.NotFound
        405, 412 -> FsError.AlreadyExists
        409 -> FsError.NotFound
        423, 507 -> FsError.Io
        else -> FsError.Io
    }, "$what $path failed: HTTP $code")

    private inline fun <T> execute(request: Request, path: String, block: (Response) -> T): T = try {
        client.newCall(request).execute().use(block)
    } catch (e: FsException) { throw e }
    catch (e: IOException) { throw FsException(FsError.Io, "Cannot reach the server for $path: ${e.message}", e) }

    // ---- parsing

    private val httpDate = ThreadLocal.withInitial { SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") } }

    private fun child(parent: Element, localName: String): Element? {
        val nodes = parent.getElementsByTagNameNS("*", localName)
        return if (nodes.length > 0) nodes.item(0) as Element else null
    }

    /** Turns a server href into an absolute path inside this file system, or null when it points outside [base]. */
    private fun pathOf(href: String): String? {
        val raw = try { URI(href).rawPath ?: href } catch (_: Exception) { href }
        val decoded = URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        val decodedBase = URLDecoder.decode(basePath.replace("+", "%2B"), "UTF-8")
        if (!decoded.startsWith(decodedBase)) return null
        val rest = decoded.removePrefix(decodedBase)
        return Paths.normalize(if (rest.isEmpty()) "/" else rest)
    }

    private fun parse(xml: ByteArray): List<FileEntry> {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isXIncludeAware = false }
        // A server's XML is not trusted: no external entities.
        try { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (_: Exception) { }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml))
        val responses = doc.getElementsByTagNameNS("*", "response")
        val out = mutableListOf<FileEntry>()
        for (i in 0 until responses.length) {
            val r = responses.item(i) as Element
            val href = child(r, "href")?.textContent?.trim() ?: continue
            val path = pathOf(href) ?: continue
            // Only the propstat that says 200 carries the values.
            val stats = r.getElementsByTagNameNS("*", "propstat")
            var ok: Element? = null
            for (j in 0 until stats.length) { val s = stats.item(j) as Element; if (child(s, "status")?.textContent?.contains("200") == true) { ok = s; break } }
            val prop = ok?.let { child(it, "prop") } ?: continue
            val isDir = child(prop, "resourcetype")?.let { child(it, "collection") } != null
            val size = child(prop, "getcontentlength")?.textContent?.trim()?.toLongOrNull() ?: 0L
            val modified = child(prop, "getlastmodified")?.textContent?.trim()?.let { try { httpDate.get()!!.parse(it)?.time } catch (_: Exception) { null } } ?: 0L
            out += FileEntry(path, isDir, if (isDir) 0 else size, modified, false, Paths.name(path).startsWith("."))
        }
        return out
    }

    private val propfindBody = ("""<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>""").toRequestBody("application/xml".toMediaType())

    private fun propfind(path: String, depth: Int): List<FileEntry>? = execute(request("PROPFIND", path, propfindBody, mapOf("Depth" to depth.toString())), path) { r ->
        when {
            r.code == 404 -> null
            r.code != 207 -> fail(r.code, path, "Listing")
            else -> parse(r.body!!.bytes())
        }
    }

    // ---- FileSystem

    override fun list(path: String): List<FileEntry> {
        val p = Paths.normalize(path)
        val all = propfind(p, 1) ?: throw FsException(FsError.NotFound, "Not found: $path")
        val self = all.firstOrNull { it.path == p }
        if (self != null && !self.isDirectory) throw FsException(FsError.NotADirectory, "Not a folder: $path")
        return all.filter { it.path != p && Paths.parent(it.path) == p }
    }

    override fun stat(path: String): FileEntry? {
        val p = Paths.normalize(path)
        val all = propfind(p, 0) ?: return null
        return all.firstOrNull { it.path == p } ?: all.firstOrNull()?.copy(path = p)
    }

    override fun openRead(path: String, offset: Long): InputStream {
        val entry = stat(path) ?: throw FsException(FsError.NotFound, "Not found: $path")
        if (entry.isDirectory) throw FsException(FsError.IsADirectory, "Is a folder: $path")
        val headers = if (offset > 0) mapOf("Range" to "bytes=$offset-") else emptyMap()
        val response = try { client.newCall(request("GET", path, headers = headers)).execute() } catch (e: IOException) { throw FsException(FsError.Io, "Cannot reach the server for $path: ${e.message}", e) }
        if (!response.isSuccessful) { response.close(); if (response.code == 416) return ByteArrayInputStream(ByteArray(0)); fail(response.code, path, "Reading") }
        val stream = response.body!!.byteStream()
        // A server that ignores Range answers 200 with everything: skip to the offset ourselves.
        if (offset > 0 && response.code == 200) { var left = offset; while (left > 0) { val n = stream.skip(left); if (n <= 0) break; left -= n } }
        return object : FilterInputStream(stream) { override fun close() { try { super.close() } finally { response.close() } } }
    }

    override fun openWrite(path: String, append: Boolean): OutputStream {
        val p = Paths.normalize(path)
        val parent = Paths.parent(p)
        if (parent != null && stat(parent)?.isDirectory != true) throw FsException(FsError.NotFound, "Not found: $path")
        if (stat(p)?.isDirectory == true) throw FsException(FsError.IsADirectory, "Is a folder: $path")
        val temp = File.createTempFile("webdav-", ".upload", tempDir)
        if (append) stat(p)?.let { openRead(p).use { input -> temp.outputStream().use { input.copyTo(it) } } }
        val file = java.io.FileOutputStream(temp, append)
        return object : FilterOutputStream(file.buffered(64 * 1024)) {
            private var closed = false
            override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len) }
            override fun close() {
                if (closed) return
                closed = true
                try {
                    super.close()
                    execute(request("PUT", p, temp.asRequestBody("application/octet-stream".toMediaType())), p) { r -> if (!r.isSuccessful) fail(r.code, p, "Writing") }
                } finally { temp.delete() }
            }
        }
    }

    override fun mkdir(path: String) {
        val p = Paths.normalize(path)
        execute(request("MKCOL", p), p) { r -> if (r.code !in 200..299) { if (r.code == 405) throw FsException(FsError.AlreadyExists, "Already exists: $path"); fail(r.code, path, "Creating") } }
    }

    override fun mkdirs(path: String) {
        val p = Paths.normalize(path)
        if (p == Paths.ROOT) return
        val existing = stat(p)
        if (existing != null) { if (!existing.isDirectory) throw FsException(FsError.NotADirectory, "Not a folder: $path"); return }
        Paths.parent(p)?.let(::mkdirs)
        try { mkdir(p) } catch (e: FsException) { if (e.error != FsError.AlreadyExists) throw e }
    }

    override fun rename(from: String, to: String) {
        val a = Paths.normalize(from); val b = Paths.normalize(to)
        if (stat(a) == null) throw FsException(FsError.NotFound, "Not found: $from")
        if (stat(b) != null) throw FsException(FsError.AlreadyExists, "Already exists: $to")
        if (Paths.isInside(b, a)) throw FsException(FsError.Io, "Cannot move a folder into itself: $from")
        execute(request("MOVE", a, null, mapOf("Destination" to url(b), "Overwrite" to "F")), a) { r -> if (r.code !in 200..299) fail(r.code, from, "Moving") }
    }

    override fun delete(path: String, recursive: Boolean) {
        val p = Paths.normalize(path)
        val entry = stat(p) ?: throw FsException(FsError.NotFound, "Not found: $path")
        if (p == Paths.ROOT) throw FsException(FsError.PermissionDenied, "The root cannot be deleted")
        if (entry.isDirectory && !recursive && list(p).isNotEmpty()) throw FsException(FsError.NotEmpty, "Folder is not empty: $path")
        execute(request("DELETE", p), p) { r -> if (r.code !in 200..299) fail(r.code, path, "Deleting") }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).followRedirects(true).build()
    }
}
