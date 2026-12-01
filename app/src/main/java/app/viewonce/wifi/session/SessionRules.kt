package app.viewonce.wifi.session

import app.viewonce.wifi.hotspot.Client
import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.hotspot.normalizeMac

enum class EndReason(val headline: String) {
    TIME_UP("Time's up"),
    POOL_USED("Data pool used up"),
    USER_ENDED("You ended the session"),
    ALL_LEFT("Everyone left"),
    NOBODY_JOINED("Nobody joined"),
    SPIKE("Stopped: unusual data spike"),
    ERROR("Stopped because of an error"),
}

enum class GuestStatus { CONNECTED, AWAY, KICKED, TIME_UP }

data class Guest(
    val mac: String,
    val name: String?,
    val ip: String?,
    val firstSeenMs: Long,
    val expiresAtMs: Long,
    val status: GuestStatus,
    val estBytes: Long = 0,
    val exactBytes: Boolean = false,
) {
    val isLive get() = status == GuestStatus.CONNECTED || status == GuestStatus.AWAY
}

data class RulesConfig(
    val poolEndFraction: Double = 0.9,
    val allLeftGraceMs: Long = 30_000,
    /** null disables "nobody joined" auto-end. */
    val nobodyJoinedTimeoutMs: Long? = 120_000,
    /** Hard ceiling measured from Share, so a session can't run forever. */
    val hardCeilingMs: Long = 90 * 60_000L,
    val spikeEnabled: Boolean = true,
    val spikeWindowMs: Long = 10_000,
    val spikeThresholdBytes: Long = 10 * MB,
    val spikeAutoEnd: Boolean = false,
    val spikeWarnCooldownMs: Long = 30_000,
    val extendMs: Long = 2 * 60_000L,
    val extendBytes: Long = 20 * MB,
)

data class SessionState(
    val plan: SessionPlan,
    val temp: HotspotConfig,
    val originalSsid: String,
    val sharedAtMs: Long,
    val firstGuestAtMs: Long? = null,
    val deadlineMs: Long? = null,
    val ceilingMs: Long,
    val poolBytes: Long,
    val baselineBytes: Long? = null,
    val usedBytes: Long = 0,
    val guestLimit: Int,
    val guests: List<Guest> = emptyList(),
    val blockedMacs: Set<String> = emptySet(),
    val emptySinceMs: Long? = null,
    val bonusMs: Long = 0,
    val samples: List<Pair<Long, Long>> = emptyList(),
    val lastSpikeWarnMs: Long? = null,
    val endReason: EndReason? = null,
    val endedAtMs: Long? = null,
    /** Manual mode: no client list, timer starts when the user confirms the hotspot is on. */
    val tracksClients: Boolean = true,
) {
    val ended get() = endReason != null
    val waitingForGuests get() = firstGuestAtMs == null
    val connectedCount get() = guests.count { it.status == GuestStatus.CONNECTED }
    val dataBytesAvailable get() = baselineBytes != null

    fun timeLeftMs(now: Long): Long? = deadlineMs?.let { (it - now).coerceAtLeast(0) }
    fun totalMs(): Long = plan.minutesMs + bonusMs
    fun poolFraction(): Float = if (poolBytes <= 0) 0f else (usedBytes.toFloat() / poolBytes).coerceIn(0f, 1f)
}

sealed interface Effect {
    data class Block(val mac: String, val reason: GuestStatus) : Effect
    data class GuestJoined(val mac: String) : Effect
    data class GuestLeft(val mac: String) : Effect
    data class SpikeWarning(val bytesInWindow: Long) : Effect
    data class End(val reason: EndReason) : Effect
}

data class TickResult(val state: SessionState, val effects: List<Effect>)

/** Pure session rules. No Android, no coroutines: every decision is a function of (state, now, inputs). */
object SessionRules {

    fun newSession(
        plan: SessionPlan,
        temp: HotspotConfig,
        originalSsid: String,
        now: Long,
        rules: RulesConfig,
        tracksClients: Boolean,
    ) = SessionState(
        plan = plan,
        temp = temp,
        originalSsid = originalSsid,
        sharedAtMs = now,
        ceilingMs = now + maxOf(rules.hardCeilingMs, plan.minutesMs * 2 + 30 * 60_000L),
        poolBytes = plan.poolBytes,
        guestLimit = plan.guestLimit,
        tracksClients = tracksClients,
    )

    /** Starts the session clock (first guest, or manual confirmation). */
    fun startClock(s: SessionState, now: Long): SessionState =
        if (s.firstGuestAtMs != null) s
        else s.copy(firstGuestAtMs = now, deadlineMs = now + s.plan.minutesMs + s.bonusMs)

    fun tick(
        state: SessionState,
        now: Long,
        clients: List<Client>?,
        interfaceBytes: Long?,
        perClient: Map<String, Long>?,
        rules: RulesConfig,
    ): TickResult {
        if (state.ended) return TickResult(state, emptyList())
        var s = state
        val effects = mutableListOf<Effect>()

        // 1. Raw traffic on the hotspot interface since the last tick (applied in step 2b).
        var delta = 0L
        if (interfaceBytes != null) {
            val base = s.baselineBytes
            if (base != null) {
                // Negative = the counter reset (interface restarted): count nothing for this tick.
                delta = (interfaceBytes - (base + s.usedBytes)).coerceAtLeast(0)
            }
        }
        val wasConnected = s.connectedCount

        // 2. Guests.
        if (clients != null && s.tracksClients) {
            val present = clients.map { it.copy(mac = normalizeMac(it.mac)) }
                .filter { it.mac !in s.blockedMacs }
                .associateBy { it.mac }
            val known = s.guests.associateBy { it.mac }
            val updated = s.guests.map { g ->
                when {
                    !g.isLive -> g
                    g.mac in present -> {
                        val c = present.getValue(g.mac)
                        g.copy(status = GuestStatus.CONNECTED, name = c.name ?: g.name, ip = c.ip ?: g.ip)
                    }
                    else -> {
                        if (g.status == GuestStatus.CONNECTED) effects += Effect.GuestLeft(g.mac)
                        g.copy(status = GuestStatus.AWAY)
                    }
                }
            }.toMutableList()
            for (c in present.values) {
                if (c.mac in known) continue
                if (s.firstGuestAtMs == null) s = startClock(s, now)
                updated += Guest(
                    mac = c.mac, name = c.name, ip = c.ip, firstSeenMs = now,
                    // A guest's own clock: full plan time (+ any extensions granted so far).
                    expiresAtMs = now + s.plan.minutesMs + s.bonusMs,
                    status = GuestStatus.CONNECTED,
                )
                effects += Effect.GuestJoined(c.mac)
            }
            s = s.copy(guests = updated)
        }

        // 2b. Only traffic while a guest is (or was, at the last tick) connected counts. With nobody
        //     connected, the interface still carries the phone's own chatter (mDNS, IPv6 router
        //     adverts, ARP...), which must not eat into the guests' pool.
        if (interfaceBytes != null) {
            val guestTraffic = !s.tracksClients || clients == null || wasConnected > 0 || s.connectedCount > 0
            val counted = if (guestTraffic) delta else 0L
            val used = s.usedBytes + counted
            s = s.copy(baselineBytes = interfaceBytes - used, usedBytes = used)
            delta = counted
        }

        // 3. Per-guest data: exact if the backend has it, else split the interval's delta evenly.
        if (perClient != null) {
            val norm = perClient.mapKeys { normalizeMac(it.key) }
            s = s.copy(guests = s.guests.map { g ->
                norm[g.mac]?.let { g.copy(estBytes = it, exactBytes = true) } ?: g
            })
        } else if (delta > 0) {
            val connected = s.guests.filter { it.status == GuestStatus.CONNECTED }
            if (connected.isNotEmpty()) {
                val share = delta / connected.size
                s = s.copy(guests = s.guests.map {
                    if (it.status == GuestStatus.CONNECTED) it.copy(estBytes = it.estBytes + share) else it
                })
            }
        }

        // 4. Per-guest expiry: only that guest is kicked.
        val expired = s.guests.filter { it.isLive && now >= it.expiresAtMs }
        if (expired.isNotEmpty()) {
            val macs = expired.map { it.mac }.toSet()
            s = s.copy(
                guests = s.guests.map { if (it.mac in macs) it.copy(status = GuestStatus.TIME_UP) else it },
                blockedMacs = s.blockedMacs + macs,
            )
            macs.forEach { effects += Effect.Block(it, GuestStatus.TIME_UP) }
        }

        // 5. Spike protection.
        if (rules.spikeEnabled && s.dataBytesAvailable) {
            val samples = (s.samples + (now to s.usedBytes)).filter { now - it.first <= rules.spikeWindowMs }
            s = s.copy(samples = samples)
            val inWindow = s.usedBytes - (samples.firstOrNull()?.second ?: s.usedBytes)
            val cooled = s.lastSpikeWarnMs?.let { now - it >= rules.spikeWarnCooldownMs } ?: true
            if (inWindow > rules.spikeThresholdBytes && cooled) {
                s = s.copy(lastSpikeWarnMs = now)
                effects += Effect.SpikeWarning(inWindow)
                if (rules.spikeAutoEnd) return finish(s, EndReason.SPIKE, now, effects)
            }
        }

        // 6. Session-level end conditions.
        if (s.dataBytesAvailable && s.usedBytes >= (s.poolBytes * rules.poolEndFraction).toLong()) {
            return finish(s, EndReason.POOL_USED, now, effects)
        }
        s.deadlineMs?.let { if (now >= it) return finish(s, EndReason.TIME_UP, now, effects) }
        if (now >= s.ceilingMs) return finish(s, EndReason.TIME_UP, now, effects)

        if (s.tracksClients) {
            if (s.firstGuestAtMs == null) {
                val timeout = rules.nobodyJoinedTimeoutMs
                if (timeout != null && now - s.sharedAtMs >= timeout) {
                    return finish(s, EndReason.NOBODY_JOINED, now, effects)
                }
            } else if (clients != null) {
                if (s.connectedCount == 0) {
                    val since = s.emptySinceMs ?: now
                    s = s.copy(emptySinceMs = since)
                    if (now - since >= rules.allLeftGraceMs) return finish(s, EndReason.ALL_LEFT, now, effects)
                } else if (s.emptySinceMs != null) {
                    s = s.copy(emptySinceMs = null)
                }
            }
        }

        return TickResult(s, effects)
    }

    private fun finish(s: SessionState, reason: EndReason, now: Long, effects: MutableList<Effect>): TickResult {
        effects += Effect.End(reason)
        return TickResult(end(s, reason, now), effects)
    }

    fun end(s: SessionState, reason: EndReason, now: Long): SessionState =
        if (s.ended) s else s.copy(endReason = reason, endedAtMs = now)

    /** +2 min for the session and every live guest, +20 MB to the pool. */
    fun extend(s: SessionState, rules: RulesConfig): SessionState {
        if (s.ended) return s
        return s.copy(
            deadlineMs = s.deadlineMs?.plus(rules.extendMs),
            bonusMs = s.bonusMs + rules.extendMs,
            poolBytes = s.poolBytes + rules.extendBytes,
            ceilingMs = s.ceilingMs + rules.extendMs,
            guests = s.guests.map { if (it.isLive) it.copy(expiresAtMs = it.expiresAtMs + rules.extendMs) else it },
        )
    }

    /** Raises the guest limit by one and grows the pool by one guest's share. */
    fun addGuestSlot(s: SessionState): SessionState {
        if (s.ended || s.guestLimit >= Presets.MAX_GUESTS) return s
        return s.copy(guestLimit = s.guestLimit + 1, poolBytes = s.poolBytes + s.plan.mbPerGuest * MB)
    }

    /**
     * Undo a kick (or a per-guest time-out): unblock the device and let it rejoin. It keeps the
     * time it had left; if that ran out meanwhile, it gets the standard extension (+2 min).
     */
    fun unkick(s: SessionState, mac: String, now: Long, rules: RulesConfig): SessionState {
        val m = normalizeMac(mac)
        if (s.ended) return s
        return s.copy(
            guests = s.guests.map { g ->
                if (g.mac == m && (g.status == GuestStatus.KICKED || g.status == GuestStatus.TIME_UP)) {
                    g.copy(status = GuestStatus.AWAY, expiresAtMs = maxOf(g.expiresAtMs, now + rules.extendMs))
                } else g
            },
            blockedMacs = s.blockedMacs - m,
        )
    }

    fun kick(s: SessionState, mac: String): SessionState {
        val m = normalizeMac(mac)
        return s.copy(
            guests = s.guests.map { if (it.mac == m) it.copy(status = GuestStatus.KICKED) else it },
            blockedMacs = s.blockedMacs + m,
        )
    }

    fun summary(s: SessionState, now: Long) = SessionSummary(
        originalSsid = s.originalSsid,
        tempSsid = s.temp.ssid,
        guests = s.guests.size,
        bytes = s.usedBytes,
        bytesKnown = s.dataBytesAvailable,
        durationMs = (s.endedAtMs ?: now) - (s.firstGuestAtMs ?: s.sharedAtMs),
        reason = s.endReason ?: EndReason.USER_ENDED,
    )
}

data class SessionSummary(
    val originalSsid: String,
    val tempSsid: String,
    val guests: Int,
    val bytes: Long,
    val bytesKnown: Boolean,
    val durationMs: Long,
    val reason: EndReason,
)
