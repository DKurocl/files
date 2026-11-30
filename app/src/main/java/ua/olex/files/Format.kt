package ua.olex.files

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import ua.olex.files.model.FileEntry

/** One line under a name: "1.2 MB, 30 Nov 2026". Folders show only the date. */
fun summaryOf(context: Context, e: FileEntry): String {
    val date = if (e.modified > 0) DateUtils.formatDateTime(context, e.modified, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR) else ""
    return if (e.isDirectory) date else listOf(Formatter.formatShortFileSize(context, e.size), date).filter { it.isNotEmpty() }.joinToString(", ")
}
