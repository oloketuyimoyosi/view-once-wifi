package app.viewonce.wifi.ui

import android.app.Application
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.viewonce.wifi.graph
import app.viewonce.wifi.hotspot.BackendRegistry
import app.viewonce.wifi.hotspot.FakeBackend
import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.hotspot.ManualBackend
import app.viewonce.wifi.hotspot.Security
import app.viewonce.wifi.engine.Engine
import app.viewonce.wifi.hotspot.shizuku.ShizukuBackend
import app.viewonce.wifi.hotspot.shizuku.ShizukuStatus
import app.viewonce.wifi.service.SessionService
import app.viewonce.wifi.session.CredentialGenerator
import app.viewonce.wifi.session.PasswordStyle
import app.viewonce.wifi.session.HostEvent
import app.viewonce.wifi.session.HostState
import app.viewonce.wifi.session.Presets
import app.viewonce.wifi.session.SessionPlan
import app.viewonce.wifi.storage.AppSettings
import app.viewonce.wifi.storage.HistoryEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

data class HistoryStats(val sessions: Int, val people: Int, val bytes: Long)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val g = app.graph
    private val shizuku: ShizukuBackend = g.registry.shizuku

    val hostState: StateFlow<HostState> = g.controller.state
    val events: SharedFlow<HostEvent> = g.controller.events
    val settings: StateFlow<AppSettings> = g.settings.settings

    private val _original = MutableStateFlow<HotspotConfig?>(null)
    val original: StateFlow<HotspotConfig?> = _original.asStateFlow()

    private val _shizukuStatus = MutableStateFlow(shizuku.status())
    val shizukuStatus: StateFlow<ShizukuStatus> = _shizukuStatus.asStateFlow()

    private val _history = MutableStateFlow(HistoryStats(0, 0, 0))
    val history: StateFlow<HistoryStats> = _history.asStateFlow()

    private val _showSettings = MutableStateFlow(false)
    val showSettings: StateFlow<Boolean> = _showSettings.asStateFlow()

    private val _diagnostics = MutableStateFlow<String?>(null)
    val diagnostics: StateFlow<String?> = _diagnostics.asStateFlow()

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ -> refreshShizuku() }
    private val binderListener = Shizuku.OnBinderReceivedListener { refreshShizuku() }
    private val deadListener = Shizuku.OnBinderDeadListener { refreshShizuku() }
    private val engineListener: () -> Unit = { refreshShizuku() }

    init {
        runCatching {
            Shizuku.addRequestPermissionResultListener(permissionListener)
            Shizuku.addBinderReceivedListenerSticky(binderListener)
            Shizuku.addBinderDeadListener(deadListener)
        }
        Engine.addReadyListener(engineListener)
        Engine.addDeadListener(engineListener)
        reloadStored()
    }

    override fun onCleared() {
        runCatching {
            Shizuku.removeRequestPermissionResultListener(permissionListener)
            Shizuku.removeBinderReceivedListener(binderListener)
            Shizuku.removeBinderDeadListener(deadListener)
        }
        Engine.removeReadyListener(engineListener)
        Engine.removeDeadListener(engineListener)
    }

    fun reloadStored() = viewModelScope.launch {
        _original.value = g.store.loadOriginal()
        _history.value = monthStats(g.store.history())
        _saved.value = g.store.savedNetworks()
        // Start from the last guest network if the user chose to keep it.
        if (settings.value.keepGuestNetwork && !keptApplied) {
            _saved.value.firstOrNull()?.let { useSaved(it) }
            keptApplied = true
        }
    }

    private fun monthStats(list: List<HistoryEntry>): HistoryStats {
        val since = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
        val recent = list.filter { it.endedAtMs >= since }
        return HistoryStats(recent.size, recent.sumOf { it.guests }, recent.sumOf { it.bytes })
    }

    fun refreshShizuku() {
        _shizukuStatus.value = shizuku.status()
    }

    fun requestShizukuPermission() = shizuku.requestPermission(REQ_SHIZUKU)

    /** Label for the backend that would be used right now. */
    fun effectiveBackendName(s: AppSettings, status: ShizukuStatus): String = when (s.backendPreference) {
        FakeBackend.ID -> "Demo mode"
        ManualBackend.ID -> "Manual mode"
        else -> if (status == ShizukuStatus.READY) "Full control" else "Full control · off"
    }

    fun isFullControl(s: AppSettings, status: ShizukuStatus) =
        s.backendPreference == FakeBackend.ID ||
            (s.backendPreference != ManualBackend.ID && status == ShizukuStatus.READY)

    // ---- Ready screen ----

    fun share(presetId: String, guests: Int) {
        val s = settings.value
        g.settings.update { it.copy(lastPresetId = presetId, lastGuests = guests) }
        val plan = SessionPlan.of(Presets.byId(presetId), guests, s.customMinutes, s.customMb)
        val ctx = getApplication<Application>()
        val t = tempCreds.value
        ContextCompat.startForegroundService(ctx, SessionService.startIntent(ctx, plan, t.ssid, t.passphrase))
    }

    // ---- Temporary network preview (shuffle or type your own) ----

    private val generator = CredentialGenerator()
    private val _tempCreds = MutableStateFlow(freshTemp())
    val tempCreds: StateFlow<HotspotConfig> = _tempCreds.asStateFlow()

    private fun style() = runCatching { PasswordStyle.valueOf(settings.value.passwordStyle) }.getOrDefault(PasswordStyle.EASY)
    private fun freshTemp() = HotspotConfig(generator.ssid(settings.value.ssidPrefix), generator.password(style()))

    fun shuffleTemp() { _tempCreds.value = freshTemp() }

    /** Changing the style regenerates just the password, keeping the name. */
    fun setPasswordStyle(style: PasswordStyle) {
        g.settings.update { it.copy(passwordStyle = style.name) }
        _tempCreds.value = _tempCreds.value.copy(passphrase = generator.password(style))
    }
    fun setTemp(ssid: String, pass: String) { _tempCreds.value = HotspotConfig(ssid, pass) }

    /** Generators for the permanent-hotspot form. */
    fun generateName(): String = generator.friendlyName()
    fun generatePassword(): String = generator.password(12)

    fun cancelStart() = g.controller.cancelStart()
    fun confirmUserToggle() = g.controller.confirmUserToggle()

    // ---- Guest names you've given (per device) ----
    val nicknames: StateFlow<Map<String, String>> = g.nicknames.names
    fun renameGuest(mac: String, name: String?) = g.nicknames.set(mac, name)

    // ---- One-tap Shizuku setup ----

    val setupState = g.shizukuSetup.state
    private val _showSetup = MutableStateFlow(false)
    val showSetup: StateFlow<Boolean> = _showSetup.asStateFlow()

    fun openSetup() { g.shizukuSetup.reset(); _showSetup.value = true }
    fun runSetup() = g.shizukuSetup.start()
    fun askShizuku() = g.shizukuSetup.askShizuku()
    fun cancelSetup() = g.shizukuSetup.cancel()
    fun submitPairingCode(code: String) = g.shizukuSetup.submitCode(code)
    fun pairAgain() = g.shizukuSetup.pairAgain()
    fun closeSetup() {
        g.shizukuSetup.cancel()
        _showSetup.value = false
        refreshShizuku()
        // Setup worked: switch back from manual mode to automatic.
        if (shizuku.status() == ShizukuStatus.READY && settings.value.backendPreference == ManualBackend.ID) setBackend(BackendRegistry.AUTO)
    }
    fun setAutoStartShizuku(on: Boolean) = g.settings.update { it.copy(autoStartShizuku = on) }

    // ---- Saved guest networks (reuse instead of growing everyone's Wi-Fi list) ----

    private val _saved = MutableStateFlow<List<HotspotConfig>>(emptyList())
    private var keptApplied = false
    val savedNetworks: StateFlow<List<HotspotConfig>> = _saved.asStateFlow()

    fun useSaved(cfg: HotspotConfig) { _tempCreds.value = HotspotConfig(cfg.ssid, cfg.passphrase) }
    fun forgetSaved(ssid: String) = viewModelScope.launch {
        g.store.forgetNetwork(ssid); _saved.value = g.store.savedNetworks()
    }
    fun setKeepGuestNetwork(keep: Boolean) = g.settings.update { it.copy(keepGuestNetwork = keep) }

    fun quickShare() {
        val s = settings.value
        if (!s.onboardingDone || hostState.value.isBusy) return
        share(s.lastPresetId, s.lastGuests)
    }

    fun setCustom(minutes: Int, mb: Int) = g.settings.update { it.copy(customMinutes = minutes, customMb = mb) }

    // ---- Session controls ----

    fun endForEveryone() = g.controller.endForEveryone()
    fun extend() = g.controller.extend()
    fun addGuestSlot() = g.controller.addGuestSlot()
    fun kick(mac: String) = g.controller.kick(mac)
    fun unkick(mac: String) = g.controller.unkick(mac)
    fun confirmManualSetup() = g.controller.confirmManualSetup()
    fun confirmManualRestore() = g.controller.confirmManualRestore()
    fun retryRestore() = g.controller.retryRestore()
    fun dismiss() {
        g.controller.dismiss(); reloadStored()
        if (!settings.value.keepGuestNetwork) shuffleTemp()
    }
    fun restoreNow() = g.controller.recover(restartHotspot = true)

    // ---- Onboarding / settings ----

    fun saveOriginal(ssid: String, pass: String?, security: Security) = viewModelScope.launch {
        val cfg = HotspotConfig(ssid.trim(), if (security == Security.OPEN) null else pass, security)
        g.store.saveOriginal(cfg)
        _original.value = cfg
    }

    /** Reads the current hotspot config through the active privileged backend, if possible. */
    suspend fun readOriginalFromPhone(): HotspotConfig? {
        val backend = when (settings.value.backendPreference) {
            FakeBackend.ID -> g.registry.demo
            ManualBackend.ID -> return null
            else -> if (shizuku.isAvailable()) shizuku else return null
        }
        return runCatching { backend.readConfig() }.getOrNull()
    }

    fun setBackend(id: String) = g.settings.update { it.copy(backendPreference = id) }
    fun completeOnboarding() = g.settings.update { it.copy(onboardingDone = true) }
    fun updateSettings(block: (AppSettings) -> AppSettings) = g.settings.update(block)

    fun openSettings() { _showSettings.value = true }
    fun closeSettings() { _showSettings.value = false; reloadStored() }

    fun loadDiagnostics() = viewModelScope.launch {
        _diagnostics.value = "Running…"
        _diagnostics.value = runCatching { shizuku.diagnostics() }.getOrElse { "Diagnostics failed: ${it.message}" }
    }
    fun clearDiagnostics() { _diagnostics.value = null }

    companion object {
        const val REQ_SHIZUKU = 4021
        val AUTO = BackendRegistry.AUTO
    }
}
