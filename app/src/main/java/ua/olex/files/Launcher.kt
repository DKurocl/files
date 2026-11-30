package ua.olex.files

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import ua.olex.files.model.Paths

/** What the screens ask the system to do; tests replace it to see the requests. */
interface Launcher {
    fun openWith(file: File)
    fun share(files: List<File>)
    fun openAccessSettings()
    /** Opens the Shizuku app (to start it or to allow Files). */
    fun openShizuku() {}
    /** Opens a web page, for installing Shizuku. */
    fun openUrl(url: String) {}
}

fun mimeOf(name: String): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(Paths.extension(name)) ?: "application/octet-stream"

class SystemLauncher(private val context: Context) : Launcher {
    private fun uri(file: File): Uri = FileProvider.getUriForFile(context, "ua.olex.files.fileprovider", file)

    private fun start(intent: Intent) {
        try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) { }
    }

    override fun openWith(file: File) {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri(file), mimeOf(file.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(Intent.createChooser(view, file.name))
    }

    override fun share(files: List<File>) {
        if (files.isEmpty()) return
        val send = if (files.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uri(files[0])).setType(mimeOf(files[0].name))
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map(::uri))).setType("*/*")
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(Intent.createChooser(send, null))
    }

    override fun openShizuku() {
        val launch = context.packageManager.getLaunchIntentForPackage(ua.olex.files.fs.shizuku.ShizukuHost.PACKAGE) ?: return
        start(launch)
    }

    override fun openUrl(url: String) { start(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    override fun openAccessSettings() {
        start(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
    }
}

internal fun Context.findActivity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.findActivity(); else -> null }
