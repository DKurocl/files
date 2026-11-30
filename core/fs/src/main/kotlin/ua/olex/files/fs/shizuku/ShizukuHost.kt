package ua.olex.files.fs.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import rikka.shizuku.Shizuku

/**
 * The real Shizuku: watches the Shizuku app, asks for permission, and binds [FileUserService] so
 * it runs as the shell user. It cannot be exercised without a phone that runs Shizuku, so the rules
 * live in [ShizukuStates] (tested) and this class only reports the facts.
 */
class ShizukuHost(private val context: Context) : ShizukuGateway {
    private val _state = MutableStateFlow(ShizukuState.NotRunning)
    override val state: StateFlow<ShizukuState> = _state

    @Volatile override var service: IFileService? = null
        private set
    private var binding = false

    private val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, FileUserService::class.java.name))
        .processNameSuffix("files").daemon(false).version(VERSION)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder?) {
            service = binder?.takeIf { it.pingBinder() }?.let { IFileService.Stub.asInterface(it) }
            binding = false
            refresh()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null; binding = false
            refresh()
        }
    }

    init {
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener { service = null; binding = false; refresh() }
        Shizuku.addRequestPermissionResultListener { _, _ -> refresh() }
        refresh()
    }

    private fun installed(): Boolean = try { context.packageManager.getPackageInfo(PACKAGE, 0); true } catch (_: PackageManager.NameNotFoundException) { false }

    @Synchronized override fun refresh() {
        val running = Shizuku.pingBinder()
        val tooOld = running && Shizuku.isPreV11()
        var granted = false; var denied = false
        if (running && !tooOld) try {
            granted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            denied = !granted && Shizuku.shouldShowRequestPermissionRationale()
        } catch (_: IllegalStateException) { /* the binder died between the two calls */ }
        if (granted && service == null && !binding) {
            binding = true
            try { Shizuku.bindUserService(args, connection) } catch (_: Throwable) { binding = false }
        }
        _state.value = ShizukuStates.of(ShizukuFacts(installed(), running, tooOld, granted, denied, service != null))
    }

    override fun requestPermission() {
        try { if (Shizuku.pingBinder() && !Shizuku.isPreV11()) Shizuku.requestPermission(REQUEST_CODE) } catch (_: IllegalStateException) { }
    }

    companion object {
        const val PACKAGE = "moe.shizuku.privileged.api"
        private const val REQUEST_CODE = 4242
        private const val VERSION = 1
    }
}
