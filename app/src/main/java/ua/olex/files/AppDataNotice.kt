package ua.olex.files

import ua.olex.files.fs.shizuku.ShizukuState

const val SHIZUKU_URL = "https://shizuku.rikka.app/download/"

enum class ShizukuAction { Install, OpenApp, Allow }

/** The one row shown in Android/data and Android/obb while Shizuku is not ready: what is wrong and the one thing to do about it. */
data class AppDataNotice(val title: String, val summary: String, val action: ShizukuAction?) {
    companion object {
        fun of(state: ShizukuState): AppDataNotice = when (state) {
            ShizukuState.Missing -> AppDataNotice("Shizuku is needed for this folder", "Android keeps app folders private. Install Shizuku, start it, then come back. Tap to get it.", ShizukuAction.Install)
            ShizukuState.Outdated -> AppDataNotice("Shizuku is too old", "Update Shizuku, then come back. Tap to get the latest version.", ShizukuAction.Install)
            ShizukuState.NotRunning -> AppDataNotice("Shizuku is not running", "Start it in the Shizuku app (wireless debugging or root), then come back. Tap to open it.", ShizukuAction.OpenApp)
            ShizukuState.NeedsPermission -> AppDataNotice("Allow Files in Shizuku", "Files needs your permission to open this folder. Tap to ask.", ShizukuAction.Allow)
            ShizukuState.Denied -> AppDataNotice("Shizuku said no", "Allow Files in the Shizuku app, then come back. Tap to open it.", ShizukuAction.OpenApp)
            ShizukuState.Connecting -> AppDataNotice("Connecting to Shizuku", "One moment.", null)
            ShizukuState.Ready -> AppDataNotice("This folder cannot be opened", "Shizuku is ready but the folder did not open. Try again.", null)
        }
    }
}
