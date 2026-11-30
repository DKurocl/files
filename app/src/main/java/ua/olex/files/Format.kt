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

/** Time left in words a notification can hold: "40 s left", "5 min left", "1 h 20 min left". */
fun etaText(seconds: Long): String = when {
    seconds < 60 -> "${seconds.coerceAtLeast(1)} s left"
    seconds < 3600 -> "${(seconds + 30) / 60} min left"
    else -> "${seconds / 3600} h ${(seconds % 3600 + 30) / 60 % 60} min left"
}
