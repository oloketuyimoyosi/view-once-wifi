package app.viewonce.wifi.storage

import android.annotation.SuppressLint
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.hotspot.Security
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted store: AES-256-GCM with a non-exportable Android Keystore key. Values are written with
 * commit() (synchronous), because the session record must be on disk before we touch the hotspot.
 */
class SecureSessionStore(context: Context) : SessionStore {
    private val prefs = context.getSharedPreferences("secure_store", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String? = runCatching {
        val (iv, data) = stored.split(":", limit = 2)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(c.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    @SuppressLint("ApplySharedPref")
    private suspend fun put(name: String, value: String?) = withContext(Dispatchers.IO) {
        val e = prefs.edit()
        if (value == null) e.remove(name) else e.putString(name, encrypt(value))
        check(e.commit()) { "Failed to persist $name" }
    }

    private suspend fun get(name: String): String? = withContext(Dispatchers.IO) {
        prefs.getString(name, null)?.let(::decrypt)
    }

    override suspend fun loadOriginal() = get(K_ORIGINAL)?.let { configFromJson(JSONObject(it)) }
    override suspend fun saveOriginal(config: HotspotConfig) = put(K_ORIGINAL, configToJson(config).toString())

    override suspend fun loadRecord(): SessionRecord? = get(K_RECORD)?.let {
        val j = JSONObject(it)
        SessionRecord(
            original = configFromJson(j.getJSONObject("original")),
            temp = configFromJson(j.getJSONObject("temp")),
            startedAtMs = j.getLong("startedAt"),
            backendId = j.getString("backend"),
        )
    }

    override suspend fun saveRecord(record: SessionRecord) = put(
        K_RECORD,
        JSONObject()
            .put("original", configToJson(record.original))
            .put("temp", configToJson(record.temp))
            .put("startedAt", record.startedAtMs)
            .put("backend", record.backendId)
            .toString(),
    )

    override suspend fun clearRecord() = put(K_RECORD, null)

    override suspend fun history(): List<HistoryEntry> {
        val arr = get(K_HISTORY)?.let { JSONArray(it) } ?: return emptyList()
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            HistoryEntry(o.getLong("t"), o.getInt("g"), o.getLong("b"), o.getLong("d"))
        }
    }

    override suspend fun addHistory(entry: HistoryEntry) {
        val list = (history() + entry).takeLast(200)
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("t", it.endedAtMs).put("g", it.guests).put("b", it.bytes).put("d", it.durationMs)) }
        put(K_HISTORY, arr.toString())
    }

    override suspend fun savedNetworks(): List<HotspotConfig> {
        val arr = get(K_SAVED)?.let { JSONArray(it) } ?: return emptyList()
        return (0 until arr.length()).map { configFromJson(arr.getJSONObject(it)) }
    }

    override suspend fun saveNetwork(config: HotspotConfig) = writeSaved(mergeSavedNetworks(savedNetworks(), config))

    override suspend fun forgetNetwork(ssid: String) = writeSaved(savedNetworks().filter { it.ssid != ssid })

    private suspend fun writeSaved(list: List<HotspotConfig>) {
        val arr = JSONArray(); list.forEach { arr.put(configToJson(it)) }
        put(K_SAVED, arr.toString())
    }

    companion object {
        private const val ALIAS = "viewonce_store_v1"
        private const val K_SAVED = "saved_networks"
        private const val K_ORIGINAL = "original"
        private const val K_RECORD = "record"
        private const val K_HISTORY = "history"

        fun configToJson(c: HotspotConfig): JSONObject = JSONObject()
            .put("ssid", c.ssid)
            .put("pass", c.passphrase ?: JSONObject.NULL)
            .put("sec", c.security.name)
            .put("max", c.maxClients)
            .put("blocked", JSONArray(c.blockedMacs.toList()))
            .put("band", c.band ?: JSONObject.NULL)
            .put("autoOff", c.autoShutdown ?: JSONObject.NULL)

        fun configFromJson(j: JSONObject): HotspotConfig {
            val b = j.optJSONArray("blocked") ?: JSONArray()
            return HotspotConfig(
                ssid = j.getString("ssid"),
                passphrase = if (j.isNull("pass")) null else j.getString("pass"),
                security = Security.fromName(j.optString("sec")),
                maxClients = j.optInt("max", 0),
                blockedMacs = (0 until b.length()).map { b.getString(it) }.toSet(),
                band = if (!j.has("band") || j.isNull("band")) null else j.getInt("band"),
                autoShutdown = if (!j.has("autoOff") || j.isNull("autoOff")) null else j.getBoolean("autoOff"),
            )
        }
    }
}
