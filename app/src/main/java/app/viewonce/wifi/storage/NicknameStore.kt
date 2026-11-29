package app.viewonce.wifi.storage

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Names the host gave to guest devices, keyed by lowercase MAC. */
class NicknameStore(context: Context) {
    private val prefs = context.getSharedPreferences("nicknames", Context.MODE_PRIVATE)
    private val _names = MutableStateFlow(read())
    val names: StateFlow<Map<String, String>> = _names.asStateFlow()

    private fun read(): Map<String, String> =
        prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    fun set(mac: String, name: String?) {
        val key = mac.lowercase()
        val clean = name?.trim()?.take(30)?.takeIf { it.isNotEmpty() }
        prefs.edit().apply { if (clean == null) remove(key) else putString(key, clean) }.apply()
        _names.value = read()
    }
}
