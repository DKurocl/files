package ua.olex.files.fs

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ua.olex.files.fs.shizuku.ShizukuFacts
import ua.olex.files.fs.shizuku.ShizukuState
import ua.olex.files.fs.shizuku.ShizukuStates

class RoutingAndStatesTest {
    private val root = Files.createTempDirectory("routing").toFile()
    private val privateRoot = Files.createTempDirectory("routing-private").toFile()
    @After fun tearDown() { root.deleteRecursively(); privateRoot.deleteRecursively() }

    private val local = LocalFileSystem(root, "local")
    private val helper = LocalFileSystem(privateRoot, "helper")
    private val routed = RoutingFileSystem(local, helper, { it.startsWith("/Android/data") }, "routed")

    @Test fun appDataPathsOnAnyVolumeAreRecognised() {
        for (p in listOf("/storage/emulated/0/Android/data", "/storage/emulated/0/Android/data/com.example", "/storage/emulated/0/Android/obb/com.example/main.1.obb", "/storage/1234-ABCD/Android/data/x", "/sdcard/Android/data", "/data/media/0/Android/obb"))
            assertTrue(p, RoutingFileSystem.isAppDataPath(p))
        for (p in listOf("/storage/emulated/0/Android", "/storage/emulated/0/Android/media/x", "/storage/emulated/0/Download/Android/data", "/storage/emulated/0/Android/database", "/storage/emulated/0/Android/dataextra", "/", "/data/data/x"))
            assertFalse(p, RoutingFileSystem.isAppDataPath(p))
    }

    @Test fun anAppsOwnFolderStaysLocal() {
        val own = RoutingFileSystem.appDataExcept("ua.olex.files")
        assertFalse(own("/storage/emulated/0/Android/data/ua.olex.files/files/x")); assertFalse(own("/storage/emulated/0/Android/obb/ua.olex.files"))
        assertTrue(own("/storage/emulated/0/Android/data/ua.olex.files.other/x")); assertTrue(own("/storage/emulated/0/Android/data/com.example"))
    }

    @Test fun eachPathGoesToItsOwnFileSystem() {
        routed.mkdirs("/Android/data/app"); routed.openWrite("/Android/data/app/a.txt").use { it.write(1) }
        routed.openWrite("/b.txt").use { it.write(2) }
        assertTrue(File(privateRoot, "Android/data/app/a.txt").exists()); assertFalse(File(root, "Android").exists())
        assertTrue(File(root, "b.txt").exists()); assertFalse(File(privateRoot, "b.txt").exists())
        assertEquals(listOf("a.txt"), routed.list("/Android/data/app").map { it.name })
    }

    @Test fun aRenameAcrossTheTwoIsCrossVolumeSoTheCallerCopies() {
        routed.openWrite("/b.txt").use { it.write(2) }
        routed.mkdirs("/Android/data/app")
        try { routed.rename("/b.txt", "/Android/data/app/b.txt"); fail("renamed across") } catch (e: FsException) { assertEquals(FsError.CrossVolume, e.error) }
        routed.rename("/b.txt", "/c.txt"); assertTrue(File(root, "c.txt").exists())
    }

    @Test fun withoutAHelperTheProtectedFoldersAreDeniedNotMissing() {
        val shizukuless = RoutingFileSystem(local, ua.olex.files.fs.shizuku.ShizukuFileSystem({ null }), { it.startsWith("/Android/data") })
        try { shizukuless.list("/Android/data"); fail("listed") } catch (e: FsException) { assertEquals(FsError.PermissionDenied, e.error) }
        root.resolve("x.txt").writeText("x")
        assertEquals(listOf("x.txt"), shizukuless.list("/").map { it.name })
    }

    private fun facts(installed: Boolean = true, running: Boolean = true, tooOld: Boolean = false, granted: Boolean = false, denied: Boolean = false, connected: Boolean = false) = ShizukuFacts(installed, running, tooOld, granted, denied, connected)

    @Test fun shizukuStatesFollowTheOrderTheOwnerFixesThings() {
        assertEquals(ShizukuState.Missing, ShizukuStates.of(facts(installed = false, running = false)))
        assertEquals(ShizukuState.NotRunning, ShizukuStates.of(facts(running = false)))
        assertEquals(ShizukuState.Outdated, ShizukuStates.of(facts(tooOld = true)))
        assertEquals(ShizukuState.NeedsPermission, ShizukuStates.of(facts()))
        assertEquals(ShizukuState.Denied, ShizukuStates.of(facts(denied = true)))
        assertEquals(ShizukuState.Connecting, ShizukuStates.of(facts(granted = true)))
        assertEquals(ShizukuState.Ready, ShizukuStates.of(facts(granted = true, connected = true)))
        // A running binder wins over a package lookup that failed (package visibility), so "running" is never reported as missing.
        assertEquals(ShizukuState.NeedsPermission, ShizukuStates.of(facts(installed = false)))
    }
}
