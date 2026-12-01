package app.viewonce.wifi.storage

import android.content.Context
import app.viewonce.wifi.hotspot.BackendRegistry
import app.viewonce.wifi.session.CredentialGenerator
import app.viewonce.wifi.session.MB
import app.viewonce.wifi.session.Presets
import app.viewonce.wifi.session.RulesConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Non-sensitive preferences. Credentials live in [SecureSessionStore]. */
data class AppSettings(
    val onboardingDone: Boolean = false,
    val backendPreference: String = BackendRegistry.AUTO,
    val ssidPrefix: String = CredentialGenerator.DEFAULT_PREFIX,
    val lastPresetId: String = Presets.DATA.id,
    val lastGuests: Int = 1,
    val customMinutes: Int = 10,
    val customMb: Int = 50,
    val spikeEnabled: Boolean = true,
    val spikeAutoEnd: Boolean = false,
    val spikeThresholdMb: Int = 10,
    val nobodyJoinedEnds: Boolean = true,
    val passwordStyle: String = "EASY",
    /** Reuse the same guest network next time instead of generating a new one. */
    val keepGuestNetwork: Boolean = false,
    /** After a reboot, restart Shizuku automatically once Wi-Fi is back (needs one-tap setup done once). */
    val autoStartShizuku: Boolean = true,
    /** Motion: pulses, springs, transitions. Also off when Android's "Remove animations" is on. */
    val animations: Boolean = true,
    /** SYSTEM / LIGHT / DARK. */
    val themeMode: String = "SYSTEM",
    /** Accent theme id (Signal, Ocean, Sunset, Grape, Graphite). */
    val accent: String = "SIGNAL",
    /** True-black dark mode for AMOLED screens. */
    val pureBlack: Boolean = false,
    /** Chimes for joins, kicks, warnings and the end of a session (silent on silent/vibrate). */
    val sounds: Boolean = true,
    /** End for everyone: restore your details, then switch the hotspot off (instead of back on). */
    val turnOffHotspotOnEnd: Boolean = true,
    /** Put the guest network on 2.4 GHz so every phone can see it. */
    val guestBand24: Boolean = true,
) {
    fun rules() = RulesConfig(
        spikeEnabled = spikeEnabled,
        spikeAutoEnd = spikeAutoEnd,
        spikeThresholdBytes = spikeThresholdMb * MB,
        nobodyJoinedTimeoutMs = if (nobodyJoinedEnds) 120_000 else null,
    )
}

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    val current: AppSettings get() = _settings.value

    private fun read() = AppSettings(
        onboardingDone = prefs.getBoolean("onboardingDone", false),
        backendPreference = prefs.getString("backend", BackendRegistry.AUTO) ?: BackendRegistry.AUTO,
        ssidPrefix = prefs.getString("prefix", CredentialGenerator.DEFAULT_PREFIX) ?: CredentialGenerator.DEFAULT_PREFIX,
        lastPresetId = prefs.getString("preset", Presets.DATA.id) ?: Presets.DATA.id,
        lastGuests = prefs.getInt("guests", 1),
        customMinutes = prefs.getInt("customMin", 10),
        customMb = prefs.getInt("customMb", 50),
        spikeEnabled = prefs.getBoolean("spike", true),
        spikeAutoEnd = prefs.getBoolean("spikeAutoEnd", false),
        spikeThresholdMb = prefs.getInt("spikeMb", 10),
        nobodyJoinedEnds = prefs.getBoolean("nobodyJoined", true),
        passwordStyle = prefs.getString("pwStyle", "EASY") ?: "EASY",
        keepGuestNetwork = prefs.getBoolean("keepGuest", false),
        autoStartShizuku = prefs.getBoolean("autoShizuku", true),
        animations = prefs.getBoolean("anim", true),
        themeMode = prefs.getString("themeMode", "SYSTEM") ?: "SYSTEM",
        accent = prefs.getString("accent", "SIGNAL") ?: "SIGNAL",
        pureBlack = prefs.getBoolean("pureBlack", false),
        sounds = prefs.getBoolean("sounds", true),
        turnOffHotspotOnEnd = prefs.getBoolean("turnOffOnEnd", true), // new key: earlier builds saved "offOnEnd"=false
        guestBand24 = prefs.getBoolean("band24", true),
    )

    fun update(block: (AppSettings) -> AppSettings) {
        val s = block(_settings.value)
        prefs.edit()
            .putBoolean("onboardingDone", s.onboardingDone)
            .putString("backend", s.backendPreference)
            .putString("prefix", s.ssidPrefix)
            .putString("preset", s.lastPresetId)
            .putInt("guests", s.lastGuests)
            .putInt("customMin", s.customMinutes)
            .putInt("customMb", s.customMb)
            .putBoolean("spike", s.spikeEnabled)
            .putBoolean("spikeAutoEnd", s.spikeAutoEnd)
            .putInt("spikeMb", s.spikeThresholdMb)
            .putBoolean("nobodyJoined", s.nobodyJoinedEnds)
            .putString("pwStyle", s.passwordStyle)
            .putBoolean("keepGuest", s.keepGuestNetwork)
            .putBoolean("autoShizuku", s.autoStartShizuku)
            .putBoolean("anim", s.animations)
            .putString("themeMode", s.themeMode)
            .putString("accent", s.accent)
            .putBoolean("pureBlack", s.pureBlack)
            .putBoolean("sounds", s.sounds)
            .putBoolean("turnOffOnEnd", s.turnOffHotspotOnEnd)
            .putBoolean("band24", s.guestBand24)
            .apply()
        _settings.value = s
    }
}
