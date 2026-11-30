package ua.olex.files

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ua.olex.family.EmptyState
import ua.olex.family.Glyph
import ua.olex.family.HeaderAction
import ua.olex.family.PageScaffold
import ua.olex.family.Surfaces
import ua.olex.files.model.Categories
import ua.olex.files.model.Category
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

enum class PreviewKind { Image, Text, Pdf, None }

private val textExtensions = setOf("txt", "md", "json", "xml", "csv", "html", "htm", "log", "kt", "kts", "java", "py", "js", "css", "yml", "yaml", "toml", "ini", "conf", "sh", "properties", "gradle", "srt", "ass", "gitignore")

const val MAX_TEXT_BYTES = 5 * 1024 * 1024

fun previewKindOf(name: String): PreviewKind = when {
    Categories.of(name) == Category.Images -> PreviewKind.Image
    Paths.extension(name) == "pdf" -> PreviewKind.Pdf
    Paths.extension(name) in textExtensions || (Paths.extension(name).isEmpty() && Categories.of(name) == Category.Other) -> PreviewKind.Text
    else -> PreviewKind.None
}

/** Text of a file: its first [MAX_TEXT_BYTES], whether more was cut, or null when the content is binary. */
fun readText(file: File): Pair<String, Boolean>? {
    file.inputStream().use { input ->
        val bytes = input.readNBytes(MAX_TEXT_BYTES + 1)
        val head = bytes.copyOf(minOf(bytes.size, 8000))
        if (head.any { it == 0.toByte() }) return null
        val cut = bytes.size > MAX_TEXT_BYTES
        return String(bytes, 0, minOf(bytes.size, MAX_TEXT_BYTES), Charsets.UTF_8) to cut
    }
}

@Composable
fun PreviewScreen(entry: FileEntry, file: File, onOpenWith: () -> Unit, onShare: () -> Unit, onBack: () -> Unit) {
    val kind = previewKindOf(entry.name)
    PageScaffold(entry.name, onBack, scroll = false, actions = {
        HeaderAction(Glyph.OPEN_IN_NEW, "Open with", onOpenWith)
        HeaderAction(Glyph.SHARE, "Share", onShare)
    }) {
        when (kind) {
            PreviewKind.Image -> ImagePreview(file)
            PreviewKind.Text -> TextPreview(file, onOpenWith)
            PreviewKind.Pdf -> PdfPreview(file, onOpenWith)
            PreviewKind.None -> NoPreview(onOpenWith)
        }
    }
}

@Composable
private fun NoPreview(onOpenWith: () -> Unit) {
    EmptyState(Glyph.DESCRIPTION, "No preview for this file", "Files can show images, text and PDF here. Anything else opens in another app.", action = "Open with", onAction = onOpenWith)
}

@Composable
private fun ImagePreview(file: File) {
    val bitmap by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > 4096) decoder.setTargetSampleSize(longest / 4096 + 1)
                }.asImageBitmap()
            }.getOrNull()
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val shown = bitmap
    if (shown == null) { EmptyState(Glyph.IMAGE, "Opening the picture", "One moment."); return }
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp))
        .pointerInput(Unit) { detectTransformGestures { _, pan, zoom, _ -> scale = (scale * zoom).coerceIn(1f, 8f); offset = if (scale == 1f) Offset.Zero else offset + pan } }
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 3f }) }) {
        Image(shown, file.name, Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }, contentScale = ContentScale.Fit)
    }
}

@Composable
private fun TextPreview(file: File, onOpenWith: () -> Unit) {
    val result by produceState<Pair<Pair<String, Boolean>?, Boolean>>(null to false, file) {
        value = withContext(Dispatchers.IO) { runCatching { readText(file) }.getOrNull() } to true
    }
    val (text, loaded) = result
    when {
        !loaded -> Unit
        text == null -> NoPreview(onOpenWith)
        else -> {
            val lines = remember(text.first) { text.first.lines() }
            LazyColumn(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).background(Surfaces.card).padding(16.dp)) {
                itemsIndexed(lines) { _, line -> Text(line.ifEmpty { " " }, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurface) }
                if (text.second) item { Text("The file is longer than 5 MB; only the start is shown.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp)) }
            }
        }
    }
}

@Composable
private fun PdfPreview(file: File, onOpenWith: () -> Unit) {
    val renderer = remember(file) { runCatching { PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)) }.getOrNull() }
    DisposableEffect(renderer) { onDispose { runCatching { renderer?.close() } } }
    if (renderer == null) { NoPreview(onOpenWith); return }
    val lock = remember(renderer) { Mutex() }
    val widthPx = with(LocalDensity.current) { 360.dp.roundToPx() * 2 }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(renderer.pageCount) { index ->
            val page by produceState<ImageBitmap?>(null, index) {
                value = withContext(Dispatchers.IO) {
                    lock.withLock {
                        runCatching {
                            renderer.openPage(index).use { p ->
                                val scale = widthPx.toFloat() / p.width
                                val bmp = Bitmap.createBitmap(widthPx, (p.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                                android.graphics.Canvas(bmp).drawColor(android.graphics.Color.WHITE)
                                p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                bmp.asImageBitmap()
                            }
                        }.getOrNull()
                    }
                }
            }
            val shown = page
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White)) {
                if (shown != null) Image(shown, "Page ${index + 1}", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                else Box(Modifier.fillMaxWidth().padding(vertical = 120.dp))
            }
        }
    }
}
