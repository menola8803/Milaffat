package app.milaffat.net

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Sparade nätverksanslutningar. Lösenord krypteras med en nyckel i telefonens nyckellager. */
object ConnStore {
    private lateinit var prefs: SharedPreferences
    private val _conns = MutableStateFlow<List<RemoteConn>>(emptyList())
    val conns: StateFlow<List<RemoteConn>> = _conns

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("network", Context.MODE_PRIVATE)
        _conns.value = load()
    }

    /** Läser om från disk (används av testerna). */
    internal fun reload() { _conns.value = load() }

    fun newId(): String = UUID.randomUUID().toString()

    fun get(id: String): RemoteConn? = _conns.value.firstOrNull { it.id == id }

    @Synchronized
    fun save(conn: RemoteConn) {
        val list = _conns.value.toMutableList()
        val i = list.indexOfFirst { it.id == conn.id }
        if (i >= 0) list[i] = conn else list += conn
        persist(list)
    }

    @Synchronized
    fun delete(id: String) = persist(_conns.value.filterNot { it.id == id })

    private fun persist(list: List<RemoteConn>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id).put("name", c.name).put("proto", c.proto.name)
                    .put("host", c.host).put("port", c.port).put("path", c.path)
                    .put("user", c.user).put("pw", if (c.password.isEmpty()) "" else Secret.encrypt(c.password))
                    .put("hostKey", c.hostKey),
            )
        }
        prefs.edit().putString("conns", arr.toString()).apply()
        _conns.value = list
    }

    private fun load(): List<RemoteConn> {
        val arr = runCatching { JSONArray(prefs.getString("conns", "[]")) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val o = arr.getJSONObject(i)
                val proto = Proto.valueOf(o.getString("proto"))
                RemoteConn(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    proto = proto,
                    host = o.getString("host"),
                    port = o.optInt("port", proto.defaultPort),
                    path = o.optString("path"),
                    user = o.optString("user"),
                    password = o.optString("pw").let { if (it.isEmpty()) "" else runCatching { Secret.decrypt(it) }.getOrDefault("") },
                    hostKey = o.optString("hostKey"),
                )
            }.getOrNull()
        }
    }
}

/** AES-GCM med en nyckel som aldrig lämnar telefonens nyckellager. */
internal object Secret {
    private const val ALIAS = "milaffat-network"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun decrypt(enc: String): String {
        val raw = Base64.decode(enc, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        return String(c.doFinal(raw, 12, raw.size - 12))
    }
}
