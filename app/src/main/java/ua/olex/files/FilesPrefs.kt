package ua.olex.files

import android.content.Context
import ua.olex.files.model.SortKey
import ua.olex.files.model.SortOrder

/** What Files remembers about how the owner likes to look at folders, and the pinned folders. */
class FilesPrefs(context: Context) {
    private val p = context.getSharedPreferences("files", Context.MODE_PRIVATE)

    var sort: SortOrder
        get() = SortOrder(SortKey.entries.getOrElse(p.getInt("sort_key", 0)) { SortKey.Name }, p.getBoolean("sort_desc", false), true)
        set(v) { p.edit().putInt("sort_key", v.key.ordinal).putBoolean("sort_desc", v.descending).apply() }

    var showHidden: Boolean
        get() = p.getBoolean("hidden", false)
        set(v) { p.edit().putBoolean("hidden", v).apply() }

    var grid: Boolean
        get() = p.getBoolean("grid", false)
        set(v) { p.edit().putBoolean("grid", v).apply() }

    var bookmarks: List<String>
        get() = p.getString("bookmarks", "")!!.split('\n').filter { it.isNotEmpty() }
        set(v) { p.edit().putString("bookmarks", v.joinToString("\n")).apply() }
}
