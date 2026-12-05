package app.viewonce.wifi.session

import app.viewonce.wifi.hotspot.BackendException
import app.viewonce.wifi.hotspot.Capability
import app.viewonce.wifi.hotspot.Client
import app.viewonce.wifi.hotspot.HotspotBackend
import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.hotspot.ManualBackend
import app.viewonce.wifi.storage.HistoryEntry
import app.viewonce.wifi.storage.SessionRecord
import app.viewonce.wifi.storage.SessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface HostState {
    data object Idle : HostState
    /** [userAction]: waiting for the user to flip the hotspot switch (phones that refuse us). */
    data class Starting(val plan: SessionPlan, val step: String, val userAction: Boolean = false) : HostState
    data class Live(
        val session: SessionState,
        val backendId: String,
        val backendName: String,
        val capabilities: Set<Capability>,
        /** Manual mode: false until the user confirms the hotspot uses the temp credentials. */
        val manualConfirmed: Boolean,
        val notice: String? = null,
    ) : HostState {
        val isManual get() = backendId == ManualBackend.ID
    }
    data class Restoring(val session: SessionState?) : HostState
    /** [manualRestore] non-null: the user must switch their hotspot back by hand. */
    data class Done(
        val summary: SessionSummary?,
        val manualRestore: HotspotConfig?,
        /** Phone refused to flip the switch at the end: true = "turn it on", false = "turn it off". */
        val toggleHint: Boolean? = null,
    ) : HostState
    data class RestoreFailed(val summary: SessionSummary?, val error: String, val original: HotspotConfig?) : HostState
    data class StartFailed(val error: String) : HostState

    val isBusy get() = this is Starting || this is Live || this is Restoring
}

sealed interface HostEvent {
    data class GuestJoined(val mac: String) : HostEvent
    data class GuestLeft(val mac: String) : HostEvent
    data class Kicked(val mac: String) : HostEvent
    data class Unkicked(val mac: String) : HostEvent
    data object Extended : HostEvent
    data class Spike(val bytesInWindow: Long) : HostEvent
    data class Message(val text: String) : HostEvent
}

class SessionController(
    private val scope: CoroutineScope,
    private val store: SessionStore,
    private val restoreManager: RestoreManager,
    private val selectBackend: suspend () -> HotspotBackend,
    private val rules: () -> RulesConfig,
    private val ssidPrefix: () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val generator: CredentialGenerator = CredentialGenerator(),
    private val tickMs: Long = 1_000,
    /** Settings → "Turn hotspot off when I end". */
    private val turnOffHotspotOnEnd: () -> Boolean = { false },
    /** Settings → "2.4 GHz for guests": every phone can see it (many budget phones have no 5 GHz). */
    private val guestBand24: () -> Boolean = { false },
) {
    private val _state = MutableStateFlow<HostState>(HostState.Idle)
    val state: StateFlow<HostState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<HostEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<HostEvent> = _events.asSharedFlow()

    private val lock = Mutex()
    private var loopJob: Job? = null
    private var backend: HotspotBackend? = null
    @Volatile private var latestClients: List<Client>? = null

    /** True once we've asked the backend to change anything for the current start. */
    @Volatile private var hotspotTouched = false

    /** Real coroutine cancellation (not a timeout, which we treat as an ordinary failure). */
    private fun Throwable.isRealCancellation() =
        this is CancellationException && this !is kotlinx.coroutines.TimeoutCancellationException

    /**
     * Starts a session. [customTemp] lets the user choose (or reshuffle) the temporary name and
     * password; otherwise fresh random ones are generated.
     */
    fun start(plan: SessionPlan, customTemp: HotspotConfig? = null) {
        if (_state.value.isBusy) return
        _state.value = HostState.Starting(plan, "Getting ready")
        hotspotTouched = false
        loopJob = scope.launch {
            try {
                kotlinx.coroutines.withTimeout(START_TIMEOUT_MS) { startInner(plan, customTemp) }
            } catch (e: Throwable) {
                if (e.isRealCancellation()) throw e
                val message = if (e is kotlinx.coroutines.TimeoutCancellationException) {
                    "Starting took too long. Check that full control is on (home screen), then try again."
                } else e.message ?: "Couldn't start sharing"
                // Anything already changed must be put back before we report the failure.
                if (hotspotTouched) {
                    _state.value = HostState.Restoring(null)
                    val r = restoreManager.restoreIfNeeded()
                    if (r is RestoreResult.Failed) {
                        _state.value = HostState.RestoreFailed(null, "Start failed ($message); restore failed: ${r.message}", r.original)
                        return@launch
                    }
                } else {
                    restoreManager.discardUntouchedRecord()
                }
                _state.value = HostState.StartFailed(message)
            }
        }
    }

    private suspend fun startInner(plan: SessionPlan, customTemp: HotspotConfig?) = kotlinx.coroutines.coroutineScope {
        // Never stack sessions: finish restoring any unfinished one first.
        when (val pending = restoreManager.restoreIfNeeded()) {
            is RestoreResult.Failed -> {
                _state.value = HostState.RestoreFailed(null, pending.message, pending.original); return@coroutineScope
            }
            is RestoreResult.NeedsManual -> {
                _state.value = HostState.Done(null, pending.original); return@coroutineScope
            }
            else -> Unit
        }
        val b = selectBackend()
        _state.value = HostState.Starting(plan, "Connecting to ${b.displayName}")
        val caps = b.capabilities()
        val live = runCatching { b.readConfig() }.getOrNull()
        val savedOriginal = store.loadOriginal()
            ?: live?.also { store.saveOriginal(it) }
            ?: throw BackendException("Add your hotspot name and password first (Settings → Your hotspot).")
        // Remember the user's own band so it comes back exactly as it was.
        val original = savedOriginal.copy(
            band = live?.band ?: savedOriginal.band,
            autoShutdown = live?.autoShutdown ?: savedOriginal.autoShutdown,
        )
        val baseTemp = customTemp?.copy(maxClients = plan.guestLimit)
            ?: generator.temporaryConfig(ssidPrefix(), plan.guestLimit)
        val temp = baseTemp.copy(
            band = if (guestBand24()) app.viewonce.wifi.hotspot.BAND_2GHZ else original.band,
            // Stay up for the whole session even while guests' phones sleep; restored at the end.
            autoShutdown = if (original.autoShutdown != null) false else null,
        )
        app.viewonce.wifi.DiagLog.log("Session", "start: guests=${plan.guestLimit}, your band=${original.band}, guest band=${temp.band}")
        if (temp.ssid == original.ssid) throw BackendException("The temporary name must be different from your own hotspot name.")

        // Persist BEFORE changing anything.
        store.saveRecord(SessionRecord(original, temp, clock(), b.id))

        _state.value = HostState.Starting(plan, "Creating a temporary network")
        hotspotTouched = true
        b.applyConfig(temp)
        // Accurate data: make sure guest traffic isn't hidden by hardware offload. Best effort:
        // if a phone refuses, sharing still works and data is just less exact.
        runCatching { b.setMeteringMode(true) }
            .onFailure { android.util.Log.w("ViewOnce/Session", "metering mode unavailable: ${it.message}") }
        if (Capability.START_STOP in caps) {
            _state.value = HostState.Starting(plan, "Turning the hotspot on")
            try {
                b.startHotspot()
            } catch (e: app.viewonce.wifi.hotspot.HotspotToggleRequired) {
                // This phone won't let us flip the switch: the guest settings are applied, so the
                // user switches the hotspot on (off and on, if it was already on) and we carry on.
                waitForUserToggle(b, plan)
            }
        }

        val r = rules()
        val tracks = Capability.LIST_CLIENTS in caps
        var session = SessionRules.newSession(plan, temp, original.ssid, clock(), r, tracks)
        // Privileged backend without a client list: clock starts now.
        if (!tracks && b.id != ManualBackend.ID) session = SessionRules.startClock(session, clock())
        backend = b
        latestClients = null
        runCatching { store.saveNetwork(temp) }
        _state.value = HostState.Live(
            session = session,
            backendId = b.id,
            backendName = b.displayName,
            capabilities = caps,
            manualConfirmed = b.id != ManualBackend.ID,
            notice = (b as? app.viewonce.wifi.hotspot.shizuku.ShizukuBackend)?.lastWarning,
        )
        // The start is done; the session loop must not be bound by the start timeout.
        scope.launch { runLoopGuarded(b, caps) }.also { loopJob = it }
        Unit
    }

    private val userToggled = MutableStateFlow(false)

    /** "It's on" button, for phones where we can't read the hotspot state. */
    fun confirmUserToggle() { userToggled.value = true }

    private suspend fun waitForUserToggle(b: HotspotBackend, plan: SessionPlan) {
        userToggled.value = false
        val wasOn = b.isHotspotOn() == true
        _state.value = HostState.Starting(
            plan,
            if (wasOn) "Turn your hotspot off, then on again" else "Turn your hotspot on",
            userAction = true,
        )
        app.viewonce.wifi.DiagLog.log("Hotspot", "waiting for the user to switch the hotspot on (was on: $wasOn)")
        if (wasOn) {
            while (!userToggled.value && b.isHotspotOn() != false) delay(700)
        }
        while (!userToggled.value && b.isHotspotOn() != true) delay(700)
        delay(1_500) // let the access point settle
        _state.value = HostState.Starting(plan, "Hotspot is on")
    }

    private suspend fun runLoopGuarded(b: HotspotBackend, caps: Set<Capability>) {
        try {
            runLoop(b, caps)
        } catch (e: Throwable) {
            if (e.isRealCancellation()) throw e
            val live = _state.value as? HostState.Live ?: return
            notice("Session stopped: ${e.message}")
            finish(SessionRules.end(live.session, EndReason.ERROR, clock()))
        }
    }

    private suspend fun runLoop(b: HotspotBackend, caps: Set<Capability>) = kotlinx.coroutines.coroutineScope {
        val clientsJob = if (Capability.LIST_CLIENTS in caps) launch {
            b.connectedClients().collect { latestClients = it }
        } else null
        try {
            while (isActive) {
                val bytes = runCatching { b.interfaceBytes() }.getOrNull()
                val per = if (Capability.PER_CLIENT_BYTES in caps) runCatching { b.perClientBytes() }.getOrNull() else null
                val effects = lock.withLock {
                    val live = _state.value as? HostState.Live ?: return@withLock null
                    val res = SessionRules.tick(live.session, clock(), latestClients, bytes, per, rules())
                    _state.value = live.copy(session = res.state)
                    res.effects
                } ?: break
                var ended = false
                for (e in effects) when (e) {
                    is Effect.Block -> launch {
                        runCatching { b.blockClient(e.mac) }.onFailure { notice("Couldn't remove a guest: ${it.message}") }
                    }
                    is Effect.GuestJoined -> _events.tryEmit(HostEvent.GuestJoined(e.mac))
                    is Effect.GuestLeft -> _events.tryEmit(HostEvent.GuestLeft(e.mac))
                    is Effect.SpikeWarning -> _events.tryEmit(HostEvent.Spike(e.bytesInWindow))
                    is Effect.End -> ended = true
                }
                if (ended) break
                delay(tickMs)
            }
        } finally {
            clientsJob?.cancel()
        }
        val live = _state.value as? HostState.Live
        if (live != null && live.session.ended) finish(live.session)
    }

    private suspend fun finish(session: SessionState) {
        _state.value = HostState.Restoring(session)
        val now = clock()
        val summary = SessionRules.summary(session, now)
        runCatching {
            store.addHistory(HistoryEntry(now, summary.guests, summary.bytes, summary.durationMs))
        }
        val turnOff = turnOffHotspotOnEnd()
        app.viewonce.wifi.DiagLog.log(
            "Session",
            "ended (${summary.reason}): ${summary.guests} guests, ${summary.bytes} bytes counted, ${summary.durationMs / 1000}s; hotspot ${if (turnOff) "will be turned off" else "restarts with your details"}",
        )
        _state.value = when (val r = restoreManager.restoreIfNeeded(turnOff = turnOff)) {
            RestoreResult.Restored, RestoreResult.AlreadyClean -> HostState.Done(summary, null)
            is RestoreResult.RestoredNeedsToggle -> HostState.Done(summary, null, toggleHint = r.turnOn)
            is RestoreResult.NeedsManual -> HostState.Done(summary, r.original)
            is RestoreResult.Failed -> HostState.RestoreFailed(summary, r.message, r.original)
        }
        backend = null
    }

    private fun notice(text: String) {
        _events.tryEmit(HostEvent.Message(text))
    }

    private fun mutateLive(block: (HostState.Live) -> HostState.Live): HostState.Live? {
        val live = _state.value as? HostState.Live ?: return null
        val next = block(live)
        _state.value = next
        return next
    }

    /** Manual mode: user confirms the hotspot now uses the temporary details. */
    fun confirmManualSetup() = scope.launch {
        lock.withLock {
            mutateLive { it.copy(manualConfirmed = true, session = SessionRules.startClock(it.session, clock())) }
        }
    }

    fun extend() = scope.launch {
        lock.withLock { mutateLive { it.copy(session = SessionRules.extend(it.session, rules())) } } ?: return@launch
        _events.tryEmit(HostEvent.Extended)
    }

    /** Let a kicked (or timed-out) guest back in. */
    fun unkick(mac: String) = scope.launch {
        lock.withLock { mutateLive { it.copy(session = SessionRules.unkick(it.session, mac, clock(), rules())) } } ?: return@launch
        _events.tryEmit(HostEvent.Unkicked(mac))
        val b = backend ?: return@launch
        runCatching { b.unblockClient(mac) }.onFailure { notice("Couldn't let that guest back in: ${it.message}") }
    }

    fun addGuestSlot() = scope.launch {
        val updated = lock.withLock {
            mutateLive { it.copy(session = SessionRules.addGuestSlot(it.session)) }
        } ?: return@launch
        _events.tryEmit(HostEvent.Extended)
        val b = backend ?: return@launch
        if (Capability.MAX_CLIENTS in updated.capabilities) {
            val s = updated.session
            runCatching {
                b.applyConfig(s.temp.copy(maxClients = s.guestLimit, blockedMacs = s.blockedMacs))
            }.onFailure { notice("Couldn't raise the guest limit: ${it.message}") }
        }
    }

    fun kick(mac: String) = scope.launch {
        lock.withLock { mutateLive { it.copy(session = SessionRules.kick(it.session, mac)) } } ?: return@launch
        _events.tryEmit(HostEvent.Kicked(mac))
        val b = backend ?: return@launch
        runCatching { b.blockClient(mac) }.onFailure { notice("Couldn't remove that guest: ${it.message}") }
    }

    fun endForEveryone() = scope.launch {
        val ended = lock.withLock {
            val live = _state.value as? HostState.Live ?: return@withLock null
            SessionRules.end(live.session, EndReason.USER_ENDED, clock()).also {
                _state.value = live.copy(session = it)
            }
        }
        if (ended != null) {
            loopJob?.cancel()
            loopJob?.join()
            finish(ended)
        } else if (_state.value is HostState.Starting) {
            cancelStart()
        }
    }

    /**
     * Cancel while "Creating a temporary network…". If nothing was sent to the hotspot yet, the
     * saved record is simply dropped; otherwise the original config is restored as usual.
     */
    fun cancelStart() = scope.launch {
        if (_state.value !is HostState.Starting) return@launch
        loopJob?.cancel()
        loopJob?.join()
        if (!hotspotTouched) {
            restoreManager.discardUntouchedRecord()
            _state.value = HostState.Idle
            return@launch
        }
        _state.value = HostState.Restoring(null)
        _state.value = restoreResultToState(restoreManager.restoreIfNeeded(), null)
    }

    fun retryRestore() = scope.launch {
        val prev = _state.value as? HostState.RestoreFailed
        _state.value = HostState.Restoring(null)
        _state.value = restoreResultToState(restoreManager.restoreIfNeeded(), prev?.summary)
    }

    fun confirmManualRestore() = scope.launch {
        val prev = _state.value as? HostState.Done
        restoreManager.confirmManualRestore()
        _state.value = HostState.Done(prev?.summary, null)
    }

    fun dismiss() {
        val s = _state.value
        if (s is HostState.Done && s.manualRestore == null) _state.value = HostState.Idle
        if (s is HostState.StartFailed) _state.value = HostState.Idle
    }

    /** App launch / service restart / Shizuku came back: finish any unfinished session. */
    fun recover(restartHotspot: Boolean = true) = scope.launch {
        if (_state.value.isBusy) return@launch
        if (!restoreManager.hasPendingRestore()) return@launch
        _state.value = HostState.Restoring(null)
        _state.value = restoreResultToState(restoreManager.restoreIfNeeded(restartHotspot), null)
    }

    private fun restoreResultToState(r: RestoreResult, summary: SessionSummary?): HostState = when (r) {
        RestoreResult.Restored -> if (summary != null) HostState.Done(summary, null) else HostState.Idle
        is RestoreResult.RestoredNeedsToggle -> HostState.Done(summary, null, toggleHint = r.turnOn)
        RestoreResult.AlreadyClean -> if (summary != null) HostState.Done(summary, null) else HostState.Idle
        is RestoreResult.NeedsManual -> HostState.Done(summary, r.original)
        is RestoreResult.Failed -> HostState.RestoreFailed(summary, r.message, r.original)
    }

    companion object {
        /** Upper bound for connect + apply + hotspot start; past this the user gets an error, not a spinner. */
        const val START_TIMEOUT_MS = 5 * 60_000L // includes time for the user to flip the switch
    }
}
