package ua.olex.files

import android.content.ClipData
import android.content.ClipboardManager
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.PageScaffold
import ua.olex.family.rememberHaptics
import ua.olex.files.fs.FileSystem
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Hashes
import ua.olex.files.model.Paths
import ua.olex.files.ops.FolderSize
import ua.olex.files.ops.FolderTotals

/** Name, place, size and dates of one item. A folder's total size and a file's checksums are worked out only when asked, since they can take long. */
@Composable
fun PropertiesScreen(entry: FileEntry, fs: FileSystem, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var totals by remember { mutableStateOf<FolderTotals?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    var md5 by remember { mutableStateOf<String?>(null) }
    var sha by remember { mutableStateOf<String?>(null) }
    fun copy(text: String) { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Checksum", text)); haptics.confirm() }
    fun start(key: String, block: suspend () -> Unit) {
        if (working != null) return
        working = key
        scope.launch { try { block() } catch (_: CancellationException) { } catch (_: Exception) { } finally { working = null } }
    }
    PageScaffold(entry.name, onBack) {
        FamilyGroup("Item", listOf(
            { p -> FamilyRow(p, "Name", entry.name) },
            { p -> FamilyRow(p, "Location", Paths.parent(entry.path) ?: "/") },
            { p -> FamilyRow(p, "Type", if (entry.isDirectory) "Folder" else Paths.extension(entry.name).uppercase().ifEmpty { "File" }) },
            { p -> FamilyRow(p, "Modified", if (entry.modified > 0) DateUtils.formatDateTime(context, entry.modified, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR) else "Unknown") },
        ))
        if (entry.isDirectory) FamilyGroup("Size", listOf { p ->
            val t = totals
            val summary = when {
                t != null -> "${Formatter.formatFileSize(context, t.bytes)}, ${t.files} file${if (t.files == 1) "" else "s"}, ${t.folders} folder${if (t.folders == 1) "" else "s"}"
                working == "size" -> "Counting..."
                else -> "Tap to count"
            }
            FamilyRow(p, "Total size", summary, onClick = if (t == null && working == null) ({ start("size") { totals = withContext(Dispatchers.IO) { val ctx = coroutineContext; FolderSize.of(fs, entry.path) { ctx.ensureActive() } } } }) else null)
        })
        else FamilyGroup("Size", listOf(
            { p -> FamilyRow(p, "Size", "${Formatter.formatFileSize(context, entry.size)} (${"%,d".format(entry.size)} bytes)") },
        ))
        if (!entry.isDirectory) FamilyGroup("Checksums", listOf(
            { p -> FamilyRow(p, "MD5", md5 ?: if (working == "MD5") "Calculating..." else "Tap to calculate", onClick = md5?.let { { copy(it) } } ?: if (working == null) ({ start("MD5") { md5 = withContext(Dispatchers.IO) { fs.openRead(entry.path).use { Hashes.hex(it, "MD5") } } } }) else null) },
            { p -> FamilyRow(p, "SHA-256", sha ?: if (working == "SHA-256") "Calculating..." else "Tap to calculate", onClick = sha?.let { { copy(it) } } ?: if (working == null) ({ start("SHA-256") { sha = withContext(Dispatchers.IO) { fs.openRead(entry.path).use { Hashes.hex(it, "SHA-256") } } } }) else null) },
        ))
    }
}
