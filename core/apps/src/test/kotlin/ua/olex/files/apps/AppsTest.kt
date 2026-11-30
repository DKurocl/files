package ua.olex.files.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AppsTest {
    @Test fun commandsAreSeparateArgumentsInTheShapeAndroidExpects() {
        assertEquals(listOf("am", "force-stop", "com.example.app"), AppCommands.forceStop("com.example.app").argv)
        assertEquals(listOf("pm", "disable-user", "--user", "0", "com.example.app"), AppCommands.disable("com.example.app").argv)
        assertEquals(listOf("pm", "enable", "--user", "0", "com.example.app"), AppCommands.enable("com.example.app").argv)
        assertEquals(listOf("appops", "set", "com.example.app", "RUN_ANY_IN_BACKGROUND", "ignore"), AppCommands.restrictBackground("com.example.app", true).argv)
        assertEquals(listOf("appops", "set", "com.example.app", "RUN_ANY_IN_BACKGROUND", "allow"), AppCommands.restrictBackground("com.example.app", false).argv)
        assertEquals(listOf("pm", "clear", "--cache-only", "com.example.app"), AppCommands.clearCache("com.example.app").argv)
        assertEquals(listOf("cmd", "package", "install-existing", "--user", "0", "com.example.app"), AppCommands.restoreSystemApp("com.example.app").argv)
    }

    @Test fun aUserAppIsUninstalledForEveryoneAndASystemAppOnlyForThisUser() {
        assertEquals(listOf("pm", "uninstall", "com.example.app"), AppCommands.uninstall("com.example.app", system = false).argv)
        assertEquals(listOf("pm", "uninstall", "--user", "0", "com.example.app"), AppCommands.uninstall("com.example.app", system = true).argv)
        assertEquals(listOf("pm", "uninstall", "-k", "com.example.app"), AppCommands.uninstall("com.example.app", system = false, keepData = true).argv)
    }

    @Test fun aNameThatIsNotAPackageNeverReachesAShell() {
        for (bad in listOf("", "app", "com.example.app; rm -rf /", "com.example.app --user 0", "../x", "com..app", "1com.app", "com.app\nid", "com.example.app && id", "\$(id).a")) {
            assertFalse(bad, AppCommands.isPackageName(bad))
            try { AppCommands.forceStop(bad); fail("accepted: $bad") } catch (_: IllegalArgumentException) { }
        }
        assertTrue(AppCommands.isPackageName("com.google.android.apps.nexuslauncher")); assertTrue(AppCommands.isPackageName("ua.olex.files")); assertTrue(AppCommands.isPackageName("org.a_b.c1"))
    }

    @Test fun theBackupFolderIsPerAppAndVersionWithASafeName() {
        assertEquals("/storage/emulated/0/Download/APKs/com.example.app-1.2.3", AppCommands.backupFolder("/storage/emulated/0/Download/", "com.example.app", "1.2.3"))
        assertEquals("/d/APKs/com.example.app-1.0__beta_", AppCommands.backupFolder("/d", "com.example.app", "1.0 /beta?"))
        assertEquals("/d/APKs/com.example.app-unknown", AppCommands.backupFolder("/d", "com.example.app", null))
    }

    @Test fun theProtectedListCoversTheSystemAndWhatIsInUse() {
        val active = ActiveApps(launcher = "com.mine.launcher", keyboard = "com.mine.keyboard", dialer = "com.mine.dialer", sms = "com.mine.sms")
        for (p in listOf("com.android.systemui", "com.android.settings", "com.android.phone", "com.google.android.gms", "moe.shizuku.privileged.api", "android", "org.microg.gms.core"))
            assertNotNull(p, ProtectedApps.reason(p, active))
        assertEquals("The launcher in use", ProtectedApps.reason("com.mine.launcher", active)); assertEquals("The keyboard in use", ProtectedApps.reason("com.mine.keyboard", active))
        assertEquals("Files itself", ProtectedApps.reason("ua.olex.files", active))
        assertNull(ProtectedApps.reason("com.example.game", active)); assertNull(ProtectedApps.reason("com.mine.launcher"))
    }

    @Test fun shellResultsSayWhetherTheyWorked() {
        assertTrue(ShellResult(0, "Success").ok); assertFalse(ShellResult(1, "").ok); assertFalse(ShellResult(0, "Failure [DELETE_FAILED_DEVICE_POLICY_MANAGER]").ok)
        assertEquals("Failure [not installed]", ShellResult(1, "\nFailure [not installed]\n").summary("Done"))
        assertEquals("Done", ShellResult(0, "Success").summary("Done"))
    }

    @Test fun permissionsAreGroupedMostHeldFirst() {
        val groups = Permissions.group(mapOf("a.b" to listOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO"), "c.d" to listOf("android.permission.CAMERA"), "e.f" to listOf("android.permission.CAMERA", "android.permission.CAMERA")))
        assertEquals(listOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO"), groups.map { it.permission })
        assertEquals(listOf("a.b", "c.d", "e.f"), groups[0].apps); assertEquals("Camera", groups[0].label); assertEquals("Record Audio", groups[1].label)
    }
}
