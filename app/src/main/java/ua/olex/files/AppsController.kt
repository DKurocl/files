package ua.olex.files

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Process
import android.provider.Settings
import android.telecom.TelecomManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ua.olex.files.apps.ActiveApps
import ua.olex.files.apps.PermissionGroup
import ua.olex.files.apps.Permissions
import ua.olex.files.apps.ProtectedApps

data class AppItem(val pkg: String, val label: String, val system: Boolean, val enabled: Boolean, val size: Long, val lastUsed: Long, val versionName: String?, val apkPaths: List<String>, val protectedReason: String?)

sealed interface AppsState {
    data object Loading : AppsState
    data class Ready(val apps: List<AppItem>, val usageGranted: Boolean, val permissions: List<PermissionGroup>) : AppsState
}

/** Everything the Apps section reads from the system. Sizes and last-used times need "usage access", which the owner grants once; without it sizes are the APK files' and last used is unknown. */
class AppsSource(private val context: Context) {
    private val pm: PackageManager get() = context.packageManager

    fun usageGranted(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }

    fun active(): ActiveApps {
        val launcher = pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        val keyboard = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
        val dialer = try { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage } catch (_: SecurityException) { null }
        val sms = Settings.Secure.getString(context.contentResolver, "sms_default_application")
        return ActiveApps(launcher, keyboard, dialer, sms, context.packageName)
    }

    fun load(): AppsState.Ready {
        val granted = usageGranted()
        val active = active()
        val now = System.currentTimeMillis()
        val usage = if (granted) context.getSystemService(UsageStatsManager::class.java).queryAndAggregateUsageStats(now - 365L * 24 * 3600 * 1000, now) else emptyMap()
        val stats = if (granted) context.getSystemService(StorageStatsManager::class.java) else null
        val packages = pm.getInstalledPackages(PackageManager.PackageInfoFlags.of((PackageManager.GET_PERMISSIONS or PackageManager.MATCH_DISABLED_COMPONENTS).toLong()))
        val grants = HashMap<String, List<String>>()
        val items = packages.mapNotNull { info -> item(info, active, usage[info.packageName]?.lastTimeUsed ?: 0, stats)?.also { _ -> grants[info.packageName] = grantedDangerous(info) } }.sortedBy { it.label.lowercase() }
        return AppsState.Ready(items, granted, Permissions.group(grants))
    }

    private fun grantedDangerous(info: PackageInfo): List<String> {
        val names = info.requestedPermissions ?: return emptyList()
        val flags = info.requestedPermissionsFlags ?: return emptyList()
        return names.filterIndexed { i, name ->
            flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 && try { pm.getPermissionInfo(name, 0).protection == android.content.pm.PermissionInfo.PROTECTION_DANGEROUS } catch (_: PackageManager.NameNotFoundException) { false }
        }
    }

    private fun item(info: PackageInfo, active: ActiveApps, lastUsed: Long, stats: StorageStatsManager?): AppItem? {
        val app = info.applicationInfo ?: return null
        val apks = listOfNotNull(app.sourceDir) + (app.splitSourceDirs?.toList() ?: emptyList())
        val size = try {
            if (stats != null) stats.queryStatsForPackage(app.storageUuid, info.packageName, Process.myUserHandle()).let { it.appBytes + it.dataBytes + it.cacheBytes } else apks.sumOf { java.io.File(it).length() }
        } catch (_: Exception) { apks.sumOf { java.io.File(it).length() } }
        return AppItem(info.packageName, pm.getApplicationLabel(app).toString(), app.flags and ApplicationInfo.FLAG_SYSTEM != 0, app.enabled, size, lastUsed, info.versionName, apks, ProtectedApps.reason(info.packageName, active))
    }

    fun launchIntent(pkg: String): Intent? = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun detailsIntent(pkg: String): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun usageSettingsIntent(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** The list of apps, loaded when the Apps tab opens (a hundred labels take a moment, so off the main thread) and again on demand. */
class AppsController(private val source: AppsSource, private val scope: CoroutineScope, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val _state = MutableStateFlow<AppsState>(AppsState.Loading)
    val state: StateFlow<AppsState> = _state
    private var loaded = false

    fun start() { if (!loaded) reload() }

    fun reload() {
        loaded = true
        scope.launch(io) { _state.value = source.load() }
    }
}
