package ua.olex.files

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ua.olex.family.Accent
import ua.olex.family.AccentDisc
import ua.olex.family.ConnectedChoice
import ua.olex.family.EmptyState
import ua.olex.family.EntryIcon
import ua.olex.family.FamilyGroup
import ua.olex.family.FamilyRow
import ua.olex.family.Glyph
import ua.olex.family.HeaderAction
import ua.olex.family.PageScaffold
import ua.olex.family.ROW_GAP_DP
import ua.olex.family.RowPlace
import ua.olex.files.apps.ShellResult
import ua.olex.files.fs.shizuku.ShizukuState

/** An app's own icon, loaded off the main thread, with a plain disc until it arrives. */
@Composable
fun AppIcon(pkg: String, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) { try { context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() } catch (_: Exception) { null } }
    }
    val shown = icon
    if (shown != null) Image(shown, null, Modifier.size(size)) else AccentDisc(Glyph.ANDROID, Accent.BATTERY, size)
}

fun appSummary(context: Context, a: AppItem): String = buildList {
    add(Formatter.formatShortFileSize(context, a.size))
    if (a.lastUsed > 0) add("used " + DateUtils.getRelativeTimeSpanString(a.lastUsed, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS))
    if (!a.enabled) add("disabled")
}.joinToString(" · ")

/** User apps, system apps and disabled ones, filtered by a few letters of the name. Usage access, once granted, adds real sizes and last-used times. */
@Composable
fun AppsScreen(state: AppsState, shizuku: ShizukuState, bottomBar: @Composable () -> Unit, onOpen: (AppItem) -> Unit, onPermissions: () -> Unit, onGrantUsage: () -> Unit, onShizukuTap: () -> Unit) {
    val context = LocalContext.current
    var kind by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf("") }
    PageScaffold("Apps", onBack = null, scroll = false, bottomBar = bottomBar, actions = { if (state is AppsState.Ready) HeaderAction(Glyph.SHIELD, "Permissions overview", onPermissions) }) {
        if (shizuku != ShizukuState.Ready) {
            val notice = AppDataNotice.of(shizuku)
            FamilyGroup(null, listOf { place -> FamilyRow(place, notice.title, "Disabling, uninstalling and the other actions need Shizuku. " + notice.summary.substringAfter(". ", notice.summary), leading = { EntryIcon(Glyph.LOCK) }, onClick = if (notice.action != null) onShizukuTap else null) })
        }
        when (state) {
            AppsState.Loading -> Text("Reading the list of apps...", style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
            is AppsState.Ready -> {
                if (!state.usageGranted) FamilyGroup(null, listOf { place -> FamilyRow(place, "Show sizes and last use", "Allow usage access once. Without it sizes are the APK files' and last use is unknown.", leading = { EntryIcon(Glyph.SCHEDULE) }, onClick = onGrantUsage) })
                ConnectedChoice(listOf("User", "System", "Disabled"), kind, { kind = it }, Modifier.fillMaxWidth())
                OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Filter by name") }, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                val shown = state.apps.filter { a -> when (kind) { 0 -> !a.system && a.enabled; 1 -> a.system && a.enabled; else -> !a.enabled } && (filter.isBlank() || filter.trim().lowercase() in a.label.lowercase() || filter.trim().lowercase() in a.pkg) }
                if (shown.isEmpty()) EmptyState(Glyph.APPS, "No apps here", if (filter.isBlank()) "Nothing in this group." else "No app matches that.")
                else LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
                    itemsIndexed(shown, key = { _, a -> a.pkg }) { i, a -> FamilyRow(RowPlace(i == 0, i == shown.lastIndex), a.label, appSummary(context, a), leading = { AppIcon(a.pkg) }, onClick = { onOpen(a) }) }
                }
            }
        }
    }
}

/** What can be done with one app. Rows that need Shizuku or are not allowed for this app are greyed, with the reason as their line. */
@Composable
fun AppDetailPage(app: AppItem, shizuku: ShizukuState, notice: String?, canOpen: Boolean, onBack: () -> Unit, onDismissNotice: () -> Unit, onAction: (AppAction) -> Unit) {
    val context = LocalContext.current
    val ready = shizuku == ShizukuState.Ready
    fun needs(): String? = if (!ready) "Needs Shizuku" else null
    PageScaffold(app.label, onBack) {
        notice?.let { NoticeBanner(it, onDismissNotice) }
        FamilyGroup("About", listOf(
            { p -> FamilyRow(p, "Package", app.pkg) },
            { p -> FamilyRow(p, "Version", app.versionName ?: "Unknown") },
            { p -> FamilyRow(p, "Size", Formatter.formatFileSize(context, app.size) + if (app.lastUsed > 0) " · used " + DateUtils.getRelativeTimeSpanString(app.lastUsed, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS) else "") },
        ))
        FamilyGroup("Open", listOf(
            { p -> FamilyRow(p, "Open", if (canOpen) null else "This app has nothing to open", enabled = canOpen, leading = { EntryIcon(Glyph.OPEN_IN_NEW) }, onClick = { onAction(AppAction.Open) }) },
            { p -> FamilyRow(p, "App info", "Android's page for this app", leading = { EntryIcon(Glyph.INFO) }, onClick = { onAction(AppAction.Info) }) },
            { p -> FamilyRow(p, "Back up the APK", "Copy it to Download/APKs", leading = { EntryIcon(Glyph.FOLDER_ZIP) }, onClick = { onAction(AppAction.Backup) }) },
        ))
        FamilyGroup("Manage", listOf(
            { p -> FamilyRow(p, "Force stop", needs(), enabled = ready && app.protectedReason == null, leading = { EntryIcon(Glyph.CLOSE) }, onClick = { onAction(AppAction.ForceStop) }) },
            { p -> FamilyRow(p, if (app.enabled) "Disable" else "Enable", app.protectedReason ?: needs() ?: if (app.enabled) "Hides it and stops it for this user" else null, enabled = ready && (app.protectedReason == null || !app.enabled), leading = { EntryIcon(Glyph.LOCK) }, onClick = { onAction(if (app.enabled) AppAction.Disable else AppAction.Enable) }) },
            { p -> FamilyRow(p, "Restrict background activity", app.protectedReason ?: needs(), enabled = ready && app.protectedReason == null, leading = { EntryIcon(Glyph.PAUSE) }, onClick = { onAction(AppAction.RestrictBackground) }) },
            { p -> FamilyRow(p, "Allow background activity", needs(), enabled = ready, leading = { EntryIcon(Glyph.PLAY_ARROW) }, onClick = { onAction(AppAction.AllowBackground) }) },
            { p -> FamilyRow(p, "Clear cache", needs(), enabled = ready, leading = { EntryIcon(Glyph.DELETE) }, onClick = { onAction(AppAction.ClearCache) }) },
            { p -> FamilyRow(p, if (app.system) "Uninstall for this user" else "Uninstall", app.protectedReason ?: needs() ?: if (app.system) "The system keeps a copy; it can be restored" else null, enabled = ready && app.protectedReason == null, danger = true, leading = { EntryIcon(Glyph.DELETE) }, onClick = { onAction(AppAction.Uninstall) }) },
        ))
    }
}

enum class AppAction { Open, Info, Backup, ForceStop, Disable, Enable, RestrictBackground, AllowBackground, ClearCache, Uninstall }

/** Every app that holds a permission, grouped by permission, most widely held first. */
@Composable
fun PermissionsPage(groups: List<ua.olex.files.apps.PermissionGroup>, labels: Map<String, String>, onBack: () -> Unit, onApp: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    PageScaffold(open?.let { g -> groups.firstOrNull { it.permission == g }?.label } ?: "Permissions", { if (open != null) open = null else onBack() }) {
        val group = open?.let { o -> groups.firstOrNull { it.permission == o } }
        if (group == null) {
            if (groups.isEmpty()) EmptyState(Glyph.SHIELD, "No permissions to show", "No app holds a permission that asks first.")
            else FamilyGroup(null, groups.map { g -> { p -> FamilyRow(p, g.label, "${g.apps.size} app${if (g.apps.size == 1) "" else "s"}", leading = { EntryIcon(Glyph.SHIELD) }, onClick = { open = g.permission }) } })
        } else FamilyGroup(null, group.apps.map { pkg -> { p -> FamilyRow(p, labels[pkg] ?: pkg, pkg, leading = { AppIcon(pkg) }, onClick = { onApp(pkg) }) } })
    }
}
