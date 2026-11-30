package ua.olex.files.apps

/** What the phone is currently using that must keep working, found at run time (the launcher, the keyboard, the dialer, Files itself). */
data class ActiveApps(val launcher: String? = null, val keyboard: String? = null, val dialer: String? = null, val sms: String? = null, val self: String = "ua.olex.files")

/**
 * Apps that must never be disabled or removed from here: the parts of Android the phone cannot run
 * without, the ones in use right now, and Shizuku, which is how these actions work at all.
 */
object ProtectedApps {
    private val fixed: Map<String, String> = mapOf(
        "android" to "Android itself",
        "com.android.systemui" to "The status bar, notifications and quick settings",
        "com.android.settings" to "Settings",
        "com.android.phone" to "Phone services",
        "com.android.server.telecom" to "Calls",
        "com.android.providers.telephony" to "Messages and mobile data",
        "com.android.providers.contacts" to "Contacts storage",
        "com.android.providers.media" to "Media storage",
        "com.android.providers.media.module" to "Media storage",
        "com.android.providers.settings" to "Settings storage",
        "com.android.providers.downloads" to "Downloads",
        "com.android.packageinstaller" to "Installing apps",
        "com.google.android.packageinstaller" to "Installing apps",
        "com.android.bluetooth" to "Bluetooth",
        "com.android.nfc" to "NFC",
        "com.android.shell" to "The shell Shizuku uses",
        "com.google.android.gms" to "Google Play services",
        "com.google.android.gsf" to "Google services framework",
        "com.android.vending" to "Google Play Store",
        "org.microg.gms.droidguard" to "microG",
        "com.google.android.apps.nexuslauncher" to "The Pixel launcher",
        "com.google.android.permissioncontroller" to "App permissions",
        "com.android.permissioncontroller" to "App permissions",
        "com.google.android.networkstack" to "Network connectivity",
        "com.android.networkstack" to "Network connectivity",
        "moe.shizuku.privileged.api" to "Shizuku, which these actions run through",
    )

    /** Why [packageName] is protected, or null when it is fair game. */
    fun reason(packageName: String, active: ActiveApps = ActiveApps()): String? = when {
        packageName == active.self -> "Files itself"
        packageName == active.launcher -> "The launcher in use"
        packageName == active.keyboard -> "The keyboard in use"
        packageName == active.dialer -> "The phone app in use"
        packageName == active.sms -> "The messages app in use"
        packageName in fixed -> fixed.getValue(packageName)
        packageName.startsWith("org.microg.") -> "microG"
        else -> null
    }
}

/** One permission and the apps that hold it, for the overview page. */
data class PermissionGroup(val permission: String, val apps: List<String>) {
    /** "android.permission.CAMERA" is "Camera". */
    val label: String get() = permission.substringAfterLast('.').lowercase().split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
}

object Permissions {
    /** Groups [granted] (package to its granted permissions) by permission, the most widely held first. */
    fun group(granted: Map<String, List<String>>): List<PermissionGroup> =
        granted.flatMap { (pkg, perms) -> perms.map { it to pkg } }.groupBy({ it.first }, { it.second })
            .map { (perm, pkgs) -> PermissionGroup(perm, pkgs.distinct().sorted()) }.sortedWith(compareByDescending<PermissionGroup> { it.apps.size }.thenBy { it.permission })
}
