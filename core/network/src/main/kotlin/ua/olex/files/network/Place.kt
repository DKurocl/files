package ua.olex.files.network

import android.content.SharedPreferences
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64

enum class Protocol(val label: String, val defaultPort: Int) {
    Smb("SMB", 445),
    Sftp("SFTP", 22),
    WebDav("WebDAV", 443),
}

/**
 * A server the owner added. [path] is the share name for SMB and the folder "/" means for SFTP and
 * WebDAV. The password is not here: it lives encrypted in the [CredentialVault], keyed by [id].
 * [hostKey] is the SFTP server's fingerprint, remembered the first time and checked after.
 */
data class Place(
    val id: String,
    val name: String,
    val protocol: Protocol,
    val host: String,
    val port: Int,
    val path: String,
    val username: String,
    val useTls: Boolean = true,
    val hostKey: String? = null,
) {
    /** Where this place appears in the one file tree the screens browse. */
    val root: String get() = "/net/$id"
}

/** Passwords, AES-256-GCM encrypted with a key that never leaves the Android Keystore. Only ciphertext reaches storage. */
class CredentialVault(private val prefs: SharedPreferences, private val key: () -> SecretKey) {
    fun put(id: String, password: String) {
        // The keystore picks the IV itself (a caller-supplied one is refused), and a fresh one every time.
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(name(id), Base64.encodeToString(cipher.iv + sealed, Base64.NO_WRAP)).apply()
    }

    /** The password, or null when there is none or it cannot be decrypted (a restored phone, a reset keystore). */
    fun get(id: String): String? {
        val stored = prefs.getString(name(id), null) ?: return null
        return try {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12)) }
            String(cipher.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
        } catch (_: Exception) { null }
    }

    fun remove(id: String) { prefs.edit().remove(name(id)).apply() }

    private fun name(id: String) = "pw.$id"
}

/** The saved places, as JSON in private preferences; passwords go to the [vault]. */
class PlaceStore(private val prefs: SharedPreferences, private val vault: CredentialVault) {
    fun all(): List<Place> {
        val text = prefs.getString("places", null) ?: return emptyList()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).map { i -> array.getJSONObject(i).let(::fromJson) }
        } catch (_: Exception) { emptyList() }
    }

    fun get(id: String): Place? = all().firstOrNull { it.id == id }

    fun password(id: String): String? = vault.get(id)

    /** Saves a new place or replaces the one with the same id; [password] null keeps the stored one. */
    fun save(place: Place, password: String?) {
        val list = all().filter { it.id != place.id } + place
        write(list)
        if (password != null) vault.put(place.id, password)
    }

    fun remove(id: String) { write(all().filter { it.id != id }); vault.remove(id) }

    fun rememberHostKey(id: String, fingerprint: String) { get(id)?.let { write(all().map { p -> if (p.id == id) it.copy(hostKey = fingerprint) else p }) } }

    private fun write(list: List<Place>) { prefs.edit().putString("places", JSONArray(list.map(::toJson)).toString()).apply() }

    private fun toJson(p: Place) = JSONObject().put("id", p.id).put("name", p.name).put("protocol", p.protocol.name).put("host", p.host).put("port", p.port)
        .put("path", p.path).put("username", p.username).put("tls", p.useTls).apply { p.hostKey?.let { put("hostKey", it) } }

    private fun fromJson(o: JSONObject) = Place(o.getString("id"), o.getString("name"), Protocol.valueOf(o.getString("protocol")), o.getString("host"), o.getInt("port"),
        o.getString("path"), o.getString("username"), o.optBoolean("tls", true), if (o.has("hostKey")) o.getString("hostKey") else null)

    companion object {
        fun newId(): String = java.util.UUID.randomUUID().toString().take(8)
    }
}
