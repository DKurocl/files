package ua.olex.files.apps

/** A command line for the shell Shizuku gives Files, as separate arguments (never one string a shell would split again). */
data class ShellCommand(val argv: List<String>) { override fun toString() = argv.joinToString(" ") }

/**
 * The commands behind the Apps actions. Package names are checked first: a name that is not a valid
 * package name never reaches a shell, whatever the caller passed.
 */
object AppCommands {
    private val valid = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    fun isPackageName(name: String) = valid.matches(name)

    private fun pkg(name: String): String { require(isPackageName(name)) { "Not a package name: $name" }; return name }

    fun forceStop(p: String) = ShellCommand(listOf("am", "force-stop", pkg(p)))
    fun disable(p: String) = ShellCommand(listOf("pm", "disable-user", "--user", "0", pkg(p)))
    fun enable(p: String) = ShellCommand(listOf("pm", "enable", "--user", "0", pkg(p)))
    fun restrictBackground(p: String, restrict: Boolean) = ShellCommand(listOf("appops", "set", pkg(p), "RUN_ANY_IN_BACKGROUND", if (restrict) "ignore" else "allow"))
    fun clearCache(p: String) = ShellCommand(listOf("pm", "clear", "--cache-only", pkg(p)))

    /** A user app is removed for everyone; a system app only for this user (it stays on the system partition and can be restored). */
    fun uninstall(p: String, system: Boolean, keepData: Boolean = false): ShellCommand = ShellCommand(buildList {
        add("pm"); add("uninstall")
        if (system) { add("--user"); add("0") }
        if (keepData) add("-k")
        add(pkg(p))
    })

    fun restoreSystemApp(p: String) = ShellCommand(listOf("cmd", "package", "install-existing", "--user", "0", pkg(p)))

    /** Where the APK set of [p] goes: Download/APKs/<package>-<version>, one folder per app and version. */
    fun backupFolder(downloads: String, p: String, versionName: String?): String = "${downloads.trimEnd('/')}/APKs/${pkg(p)}-${(versionName ?: "unknown").replace(Regex("[^A-Za-z0-9._+-]"), "_")}"
}

/** The outcome of a shell command: its exit code and what it printed. */
data class ShellResult(val exitCode: Int, val output: String) {
    val ok: Boolean get() = exitCode == 0 && !output.contains("Failure") && !output.contains("Exception")
    /** One line for a notice. */
    fun summary(done: String): String = if (ok) done else output.lineSequence().firstOrNull { it.isNotBlank() }?.take(160) ?: "Failed (exit code $exitCode)"
}
