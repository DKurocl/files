package ua.olex.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.ThumbnailUtils
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.Size
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import ua.olex.files.model.Categories
import ua.olex.files.model.Category
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

/**
 * Small pictures for rows: an image, a video frame, an album cover, an app icon, the first page of a
 * PDF. A row asks for its thumbnail only while it is on screen (it is composed), at most three are
 * decoded at once, and results are kept in a 32 MB memory cache. Anything that cannot be decoded
 * gives null and the row keeps its type icon.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Thumbnails(private val context: Context, private val file: (FileEntry) -> File, dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(3)) {
    private val dispatcher = dispatcher
    private val cache = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    var decoded = 0
        private set

    suspend fun load(entry: FileEntry, px: Int): Bitmap? {
        val key = "${entry.path}|${entry.modified}|${entry.size}|$px"
        cache.get(key)?.let { return it }
        val bitmap = withContext(dispatcher) { runCatching { decode(entry, file(entry), px) }.getOrNull() } ?: return null
        decoded++
        cache.put(key, bitmap)
        return bitmap
    }

    private fun decode(entry: FileEntry, f: File, px: Int): Bitmap? {
        val size = Size(px, px)
        return when (Categories.of(entry.name)) {
            Category.Images -> ThumbnailUtils.createImageThumbnail(f, size, null)
            Category.Video -> ThumbnailUtils.createVideoThumbnail(f, size, null)
            Category.Audio -> ThumbnailUtils.createAudioThumbnail(f, size, null)
            Category.Apks -> if (Paths.extension(entry.name) == "apk") apkIcon(f, px) else null
            Category.Documents -> if (Paths.extension(entry.name) == "pdf") pdfFirstPage(f, px) else null
            else -> null
        }
    }

    private fun apkIcon(f: File, px: Int): Bitmap? {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(f.path, 0) ?: return null
        val app = info.applicationInfo ?: return null
        app.sourceDir = f.path; app.publicSourceDir = f.path
        return app.loadIcon(pm).toBitmap(px, px)
    }

    private fun pdfFirstPage(f: File, px: Int): Bitmap? =
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                if (renderer.pageCount == 0) return null
                renderer.openPage(0).use { page ->
                    val scale = px.toFloat() / minOf(page.width, page.height)
                    val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    Canvas(bitmap).drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }
}
