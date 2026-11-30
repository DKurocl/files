package ua.olex.files.network

import android.content.Context
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ua.olex.files.fs.FsError
import ua.olex.files.fs.FsException
import ua.olex.files.fs.LocalFileSystem

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlacesTest {
    private val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("places-test", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    private var key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val vault = CredentialVault(prefs, { key })
    private val store = PlaceStore(prefs, vault)
    private val roots = mutableListOf<File>()
    @After fun tearDown() { roots.forEach { it.deleteRecursively() } }

    private val nas = Place("nas1", "NAS", Protocol.Smb, "nas.local", 445, "media", "olex")

    @Test fun thePasswordIsStoredEncryptedAndComesBack() {
        vault.put("a", "päss wörd д")
        assertEquals("päss wörd д", vault.get("a"))
        val raw = prefs.all.entries.single { it.key == "pw.a" }.value as String
        assertFalse("the password must not appear in storage", raw.contains("pass") || raw.contains("wörd"))
        vault.put("a", "second"); assertEquals("second", vault.get("a"))
        vault.remove("a"); assertNull(vault.get("a"))
    }

    @Test fun twoEncryptionsOfTheSamePasswordDiffer() {
        vault.put("a", "same"); val one = prefs.getString("pw.a", null)
        vault.put("a", "same"); val two = prefs.getString("pw.a", null)
        assertNotEquals(one, two)
    }

    @Test fun aLostKeyMeansNoPasswordNotACrashOrAWrongOne() {
        vault.put("a", "secret")
        key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertNull(vault.get("a"))
    }

    @Test fun tamperedStorageIsRefused() {
        vault.put("a", "secret")
        val raw = android.util.Base64.decode(prefs.getString("pw.a", null), android.util.Base64.NO_WRAP)
        raw[raw.size - 1] = (raw[raw.size - 1].toInt() xor 1).toByte()
        prefs.edit().putString("pw.a", android.util.Base64.encodeToString(raw, android.util.Base64.NO_WRAP)).commit()
        assertNull(vault.get("a"))
    }

    @Test fun placesSurviveAReloadAndKeepTheirPasswordApart() {
        store.save(nas, "hunter2")
        store.save(Place("web", "Cloud", Protocol.WebDav, "dav.example.com", 443, "/remote.php/dav/files/olex", "olex", useTls = true), "w3b")
        val reloaded = PlaceStore(prefs, CredentialVault(prefs, { key }))
        assertEquals(listOf("nas1", "web"), reloaded.all().map { it.id })
        assertEquals(nas, reloaded.get("nas1"))
        assertEquals("hunter2", reloaded.password("nas1")); assertEquals("w3b", reloaded.password("web"))
        assertFalse(prefs.getString("places", "")!!.contains("hunter2"))
    }

    @Test fun savingWithoutAPasswordKeepsTheOldOneAndRemovingForgetsIt() {
        store.save(nas, "hunter2")
        store.save(nas.copy(name = "Home NAS"), null)
        assertEquals("Home NAS", store.get("nas1")!!.name); assertEquals("hunter2", store.password("nas1"))
        store.remove("nas1")
        assertNull(store.get("nas1")); assertNull(store.password("nas1"))
    }

    @Test fun theHostKeyIsRememberedOnce() {
        val sftp = Place("s", "Server", Protocol.Sftp, "host", 22, "/", "me")
        store.save(sftp, "x")
        store.rememberHostKey("s", "SHA256:abc")
        assertEquals("SHA256:abc", store.get("s")!!.hostKey)
        val verifier = TrustOnFirstUse({ store.get("s")!!.hostKey }, { store.rememberHostKey("s", it) })
        assertEquals(listOf<String>(), verifier.findExistingAlgorithms("host", 22))
    }

    private fun mounted(): Pair<NetworkMountFileSystem, Map<String, File>> {
        val local = Files.createTempDirectory("mount-local").toFile().also(roots::add)
        val a = Files.createTempDirectory("place-a").toFile().also(roots::add)
        val b = Files.createTempDirectory("place-b").toFile().also(roots::add)
        val map = mapOf("a" to a, "b" to b)
        return NetworkMountFileSystem(LocalFileSystem(local), { id -> map[id]?.let { LocalFileSystem(it, "place-$id") } }) to (map + ("local" to local))
    }

    @Test fun placesAreFoldersOfOneTreeAndPathsComeBackLifted() {
        val (fs, dirs) = mounted()
        fs.mkdirs("/net/a/Photos"); fs.openWrite("/net/a/Photos/x.txt").use { it.write(7) }
        assertTrue(File(dirs.getValue("a"), "Photos/x.txt").exists())
        assertEquals(listOf("/net/a/Photos/x.txt"), fs.list("/net/a/Photos").map { it.path })
        assertEquals("/net/a/Photos", fs.stat("/net/a/Photos")!!.path)
        fs.openWrite("/plain.txt").use { it.write(1) }
        assertTrue(File(dirs.getValue("local"), "plain.txt").exists()); assertFalse(File(dirs.getValue("a"), "plain.txt").exists())
    }

    @Test fun renameWorksInsideOnePlaceAndIsCrossVolumeBetweenThem() {
        val (fs, _) = mounted()
        fs.openWrite("/net/a/one.txt").use { it.write(1) }
        fs.rename("/net/a/one.txt", "/net/a/two.txt")
        assertEquals(listOf("two.txt"), fs.list("/net/a").map { it.name })
        for (target in listOf("/net/b/two.txt", "/two.txt")) try { fs.rename("/net/a/two.txt", target); fail("renamed across") } catch (e: FsException) { assertEquals(FsError.CrossVolume, e.error) }
    }

    @Test fun anUnknownPlaceIsNotFoundAndReleaseClosesEverything() {
        val (fs, _) = mounted()
        try { fs.list("/net/zzz"); fail("listed") } catch (e: FsException) { assertEquals(FsError.NotFound, e.error) }
        fs.openWrite("/net/a/x").use { it.write(1) }
        fs.releaseAll()
        assertEquals(listOf("x"), fs.list("/net/a").map { it.name }) // reconnects on use
    }
}
