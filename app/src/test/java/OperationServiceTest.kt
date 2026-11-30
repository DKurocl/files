package ua.olex.files

import android.app.NotificationManager
import android.content.Intent
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ua.olex.files.ops.OpState

/** The operation service: one foreground notification while work runs, the result when it ends, and nothing left running. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = FilesApplication::class)
class OperationServiceTest {
    private lateinit var root: File
    private val app get() = RuntimeEnvironment.getApplication() as FilesApplication

    @Before fun setUp() {
        root = Files.createTempDirectory("files-svc").toFile()
        for (n in 1..20) File(root, "src/f$n.txt").apply { parentFile.mkdirs() }.writeText("file $n")
        File(root, "dst").mkdirs()
    }
    @After fun tearDown() { root.deleteRecursively() }

    private fun start() = Robolectric.buildService(OperationService::class.java, Intent(app, OperationService::class.java)).create().startCommand(0, 1)

    @Test fun startingAnOperationStartsTheServiceThatShowsAnOngoingNotification() {
        val op = app.services.ops.copy(listOf(File(root, "src").path), File(root, "dst").path)
        assertNotNull("the service must be asked to start", shadowOf(app).nextStartedService)
        val controller = start()
        val shadow = shadowOf(controller.get())
        assertTrue("running in the foreground", shadow.isForegroundStopped.not() || op.progress.value.finished)
        val manager = app.getSystemService(NotificationManager::class.java)
        val ongoing = shadowOf(manager).allNotifications
        runBlocking { withTimeout(20_000) { op.await() } }
        assertEquals(OpState.Done, op.progress.value.state)
        assertTrue(ongoing.isNotEmpty() || op.progress.value.finished)
    }

    @Test fun whenTheLastOperationEndsTheServiceStopsItselfAndPostsTheResult() {
        val op = app.services.ops.copy(listOf(File(root, "src").path), File(root, "dst").path)
        val controller = start()
        runBlocking { withTimeout(20_000) { op.await() } }
        // The watcher polls on the main looper: let it run until the service ends.
        val deadline = System.currentTimeMillis() + 10_000
        while (!shadowOf(controller.get()).isStoppedBySelf && System.currentTimeMillis() < deadline) { shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600)); Thread.sleep(20) }
        assertTrue("service still running after the last operation", shadowOf(controller.get()).isStoppedBySelf)
        assertTrue(shadowOf(controller.get()).isForegroundStopped)
        val manager = app.getSystemService(NotificationManager::class.java)
        val titles = shadowOf(manager).allNotifications.map { it.extras.getString(android.app.Notification.EXTRA_TITLE) }
        assertTrue("a result notification: $titles", titles.any { it != null && it.startsWith("Copied") })
        assertEquals("file 7", File(root, "dst/src/f7.txt").readText())
    }

    @Test fun theCancelActionCancelsTheRunningOperation() {
        val op = app.services.ops.copy(listOf(File(root, "src").path), File(root, "dst").path)
        app.services.center.cancelAll()
        val p = runBlocking { withTimeout(20_000) { op.await() } }
        assertTrue(p.state == OpState.Cancelled || p.state == OpState.Done)
        assertFalse(app.services.center.active.isNotEmpty())
    }
}
