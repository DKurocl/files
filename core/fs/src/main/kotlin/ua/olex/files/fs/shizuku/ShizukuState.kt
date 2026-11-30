package ua.olex.files.fs.shizuku

/** Where Shizuku stands, in the order the owner has to fix things. */
enum class ShizukuState {
    /** The Shizuku app is not installed. */
    Missing,
    /** Installed, but too old to run a user service. */
    Outdated,
    /** Installed, not started (it needs wireless debugging, adb or root each time the phone boots). */
    NotRunning,
    /** Running; Files has not been allowed yet. */
    NeedsPermission,
    /** The owner said no; only the Shizuku app can change that now. */
    Denied,
    /** Allowed; the helper process is starting. */
    Connecting,
    /** The helper answers: Android/data and Android/obb are open. */
    Ready,
}

/** What the rest of the app needs to know about Shizuku and the helper it hosts. */
interface ShizukuGateway {
    val state: kotlinx.coroutines.flow.StateFlow<ShizukuState>

    /** The helper, or null while [state] is not [ShizukuState.Ready]. */
    val service: IFileService?

    /** Asks Shizuku to allow Files (a system dialog from the Shizuku app). */
    fun requestPermission()

    /** Looks again, for when the owner comes back from the Shizuku app. */
    fun refresh()
}

/** What [ShizukuHost] reads from the world, apart so the decision can be tested. */
data class ShizukuFacts(val installed: Boolean, val running: Boolean, val tooOld: Boolean, val granted: Boolean, val denied: Boolean, val serviceConnected: Boolean)

object ShizukuStates {
    fun of(f: ShizukuFacts): ShizukuState = when {
        !f.installed && !f.running -> ShizukuState.Missing
        f.running && f.tooOld -> ShizukuState.Outdated
        !f.running -> ShizukuState.NotRunning
        f.granted -> if (f.serviceConnected) ShizukuState.Ready else ShizukuState.Connecting
        f.denied -> ShizukuState.Denied
        else -> ShizukuState.NeedsPermission
    }
}

/** For tests and for builds without Shizuku: a gateway with a fixed answer. */
class FixedShizuku(initial: ShizukuState = ShizukuState.Missing, override var service: IFileService? = null) : ShizukuGateway {
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(initial)
    override val state: kotlinx.coroutines.flow.StateFlow<ShizukuState> = _state
    var permissionRequests = 0
    fun set(state: ShizukuState) { _state.value = state }
    override fun requestPermission() { permissionRequests++ }
    override fun refresh() {}
}
