package app.viewonce.wifi.session

import app.viewonce.wifi.hotspot.Client
import app.viewonce.wifi.hotspot.HotspotConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRulesTest {
    private val rules = RulesConfig(spikeEnabled = false)
    private val temp = HotspotConfig("ViewOnce_1234", "abcdefghjkmn", maxClients = 2)
    private val plan = SessionPlan("data", minutesPerGuest = 5, mbPerGuest = 30, guestLimit = 2)
    private val a = Client("AA:AA:AA:AA:AA:01")
    private val b = Client("aa:aa:aa:aa:aa:02")

    private fun new(now: Long = 0, r: RulesConfig = rules, tracks: Boolean = true) =
        SessionRules.newSession(plan, temp, "Home", now, r, tracks)

    private fun SessionState.t(now: Long, clients: List<Client>?, bytes: Long? = null, r: RulesConfig = rules) =
        SessionRules.tick(this, now, clients, bytes, null, r)

    @Test fun poolIsPresetTimesGuests() {
        assertEquals(60 * MB, new().poolBytes)
    }

    @Test fun sessionTimerStartsAtFirstGuestNotAtShare() {
        var s = new().t(10_000, emptyList()).state
        assertNull(s.deadlineMs)
        s = s.t(20_000, listOf(a)).state
        assertEquals(20_000L, s.firstGuestAtMs)
        assertEquals(20_000L + 5 * 60_000, s.deadlineMs)
    }

    @Test fun timerExpiryEndsSession() {
        var s = new().t(0, listOf(a)).state
        val r = s.t(5 * 60_000L, listOf(a))
        assertEquals(EndReason.TIME_UP, r.state.endReason)
        assertTrue(r.effects.any { it is Effect.End })
    }

    @Test fun perGuestTimerKicksOnlyThatGuest() {
        val minute = 60_000L
        var s = new().t(0, listOf(a)).state
        s = SessionRules.extend(s, rules) // session now 7 min, guest A expires at 7 min
        s = s.t(3 * minute, listOf(a, b)).state // B joins at 3 min -> expires at 3 + 5 + 2 = 10 min
        val r = s.t(7 * minute, listOf(a, b))
        // A's own clock and the session deadline both hit 7 min: session ends.
        assertEquals(EndReason.TIME_UP, r.state.endReason)

        // Separate scenario: extend twice so the session outlives guest A.
        var s2 = new().t(0, listOf(a)).state
        s2 = s2.t(2 * minute, listOf(a, b)).state
        s2 = s2.copy(deadlineMs = 30 * minute)
        val r2 = s2.t(5 * minute, listOf(a, b))
        assertTrue(r2.effects.contains(Effect.Block(a.mac.lowercase(), GuestStatus.TIME_UP)))
        assertEquals(GuestStatus.TIME_UP, r2.state.guests.first { it.mac == a.mac.lowercase() }.status)
        assertEquals(GuestStatus.CONNECTED, r2.state.guests.first { it.mac == b.mac }.status)
        assertNull(r2.state.endReason)
    }

    @Test fun reconnectingGuestKeepsOriginalExpiry() {
        var s = new().t(0, listOf(a)).state
        s = s.t(1_000, emptyList()).state
        s = s.t(2_000, listOf(a)).state
        assertEquals(1, s.guests.size)
        assertEquals(5 * 60_000L, s.guests.single().expiresAtMs)
    }

    @Test fun poolEndsAtNinetyPercent() {
        var s = new().t(0, listOf(a), bytes = 1_000).state
        s = s.t(1_000, listOf(a), bytes = 1_000 + (60 * MB * 0.89).toLong()).state
        assertNull(s.endReason)
        s = s.t(2_000, listOf(a), bytes = 1_000 + (60 * MB * 0.9).toLong()).state
        assertEquals(EndReason.POOL_USED, s.endReason)
    }

    @Test fun counterResetDoesNotLoseUsage() {
        var s = new().t(0, listOf(a), bytes = 5_000).state
        s = s.t(1_000, listOf(a), bytes = 15_000).state
        assertEquals(10_000L, s.usedBytes)
        s = s.t(2_000, listOf(a), bytes = 200).state // interface restarted
        assertEquals(10_000L, s.usedBytes)
        s = s.t(3_000, listOf(a), bytes = 1_200).state
        assertEquals(11_000L, s.usedBytes)
    }

    @Test fun allLeftEndsAfterGrace() {
        var s = new().t(0, listOf(a)).state
        s = s.t(1_000, emptyList()).state
        assertNull(s.endReason)
        s = s.t(30_999, emptyList()).state
        assertNull(s.endReason)
        s = s.t(31_000, emptyList()).state
        assertEquals(EndReason.ALL_LEFT, s.endReason)
    }

    @Test fun allLeftTimerResetsWhenSomeoneJoins() {
        var s = new().t(0, listOf(a)).state
        s = s.t(1_000, emptyList()).state
        s = s.t(20_000, listOf(b)).state
        assertNull(s.emptySinceMs)
        s = s.t(45_000, listOf(b)).state
        assertNull(s.endReason)
    }

    @Test fun nobodyJoinedEndsAfterTwoMinutes() {
        var s = new().t(119_000, emptyList()).state
        assertNull(s.endReason)
        s = s.t(120_000, emptyList()).state
        assertEquals(EndReason.NOBODY_JOINED, s.endReason)
    }

    @Test fun nobodyJoinedCanBeDisabled() {
        val r = rules.copy(nobodyJoinedTimeoutMs = null)
        val s = new(r = r).t(10 * 60_000L, emptyList(), r = r).state
        assertNull(s.endReason)
    }

    @Test fun hardCeilingStopsSession() {
        // 5-min plan: ceiling = max(rule, 2 × plan + 30 min) = 40 min after Share.
        val r = rules.copy(hardCeilingMs = 60_000, nobodyJoinedTimeoutMs = null)
        val fresh = new(r = r)
        assertEquals(40 * 60_000L, fresh.ceilingMs)
        assertNull(fresh.t(39 * 60_000L, emptyList(), r = r).state.endReason)
        assertEquals(EndReason.TIME_UP, fresh.t(40 * 60_000L, emptyList(), r = r).state.endReason)
    }

    @Test fun longPlansGetALongerCeiling() {
        // A 4-hour plan (e.g. a 20 GB download) must not be cut at the default 90 minutes.
        val big = SessionPlan("custom", minutesPerGuest = 240, mbPerGuest = 20480, guestLimit = 1)
        val s = SessionRules.newSession(big, temp, "Home", 0, rules, true)
        assertEquals((240 * 2 + 30) * 60_000L, s.ceilingMs)
        assertEquals(20480L * MB, s.poolBytes)
    }

    @Test fun kickBlocksAndIgnoresGuest() {
        var s = new().t(0, listOf(a, b)).state
        s = SessionRules.kick(s, a.mac)
        assertTrue(a.mac.lowercase() in s.blockedMacs)
        s = s.t(1_000, listOf(a, b)).state
        assertEquals(GuestStatus.KICKED, s.guests.first { it.mac == a.mac.lowercase() }.status)
        assertEquals(1, s.connectedCount)
    }

    @Test fun extendAddsTimeAndData() {
        var s = new().t(0, listOf(a)).state
        val before = s.deadlineMs!!
        s = SessionRules.extend(s, rules)
        assertEquals(before + 120_000, s.deadlineMs)
        assertEquals(80 * MB, s.poolBytes)
        assertEquals(before + 120_000, s.guests.single().expiresAtMs)
    }

    @Test fun extendBeforeFirstGuestIsAppliedLater() {
        var s = SessionRules.extend(new(), rules)
        s = s.t(5_000, listOf(a)).state
        assertEquals(5_000L + 7 * 60_000, s.deadlineMs)
    }

    @Test fun addGuestSlotRaisesLimitAndPoolCappedAtEight() {
        var s = new()
        s = SessionRules.addGuestSlot(s)
        assertEquals(3, s.guestLimit)
        assertEquals(90 * MB, s.poolBytes)
        repeat(10) { s = SessionRules.addGuestSlot(s) }
        assertEquals(8, s.guestLimit)
    }

    @Test fun perGuestEstimateSplitsTrafficAmongConnected() {
        var s = new().t(0, listOf(a, b), bytes = 0).state
        s = s.t(1_000, listOf(a, b), bytes = 2_000).state
        assertEquals(listOf(1_000L, 1_000L), s.guests.map { it.estBytes })
    }

    @Test fun spikeWarnsAndOptionallyEnds() {
        val r = RulesConfig(spikeEnabled = true, spikeThresholdBytes = 10 * MB, spikeAutoEnd = false)
        var s = new(r = r).t(0, listOf(a), bytes = 0, r = r).state
        s = s.t(1_000, listOf(a), bytes = 1 * MB, r = r).state
        val warn = s.t(5_000, listOf(a), bytes = 12 * MB, r = r)
        assertTrue(warn.effects.any { it is Effect.SpikeWarning })
        assertNull(warn.state.endReason)

        val r2 = r.copy(spikeAutoEnd = true)
        var s2 = new(r = r2).t(0, listOf(a), bytes = 0, r = r2).state
        s2 = s2.t(5_000, listOf(a), bytes = 12 * MB, r = r2).state
        assertEquals(EndReason.SPIKE, s2.endReason)
    }

    @Test fun manualModeClockStartsOnConfirmAndIgnoresClients() {
        var s = new(tracks = false)
        s = s.t(200_000, null).state
        assertNull(s.endReason) // no "nobody joined" without a client list
        s = SessionRules.startClock(s, 200_000)
        assertNotNull(s.deadlineMs)
        s = s.t(200_000 + 5 * 60_000L, null).state
        assertEquals(EndReason.TIME_UP, s.endReason)
    }

    @Test fun endedSessionIgnoresFurtherTicks() {
        val s = SessionRules.end(new(), EndReason.USER_ENDED, 1)
        val r = s.t(2, listOf(a))
        assertTrue(r.effects.isEmpty())
        assertEquals(EndReason.USER_ENDED, r.state.endReason)
    }

    // ---- Data only counts while a guest is connected ----

    @Test fun noTrafficCountedWhileNobodyConnected() {
        // The phone's own chatter on the hotspot interface must not eat the pool.
        var s = new().t(0, emptyList(), bytes = 1_000).state
        s = s.t(1_000, emptyList(), bytes = 50_000).state
        s = s.t(2_000, emptyList(), bytes = 90_000).state
        assertEquals(0L, s.usedBytes)
        // A guest joins: their traffic counts from here on, not the earlier chatter.
        s = s.t(3_000, listOf(a), bytes = 100_000).state
        assertEquals(10_000L, s.usedBytes)
        s = s.t(4_000, listOf(a), bytes = 130_000).state
        assertEquals(40_000L, s.usedBytes)
    }

    @Test fun trafficRightAfterLastGuestLeavesStillCounts() {
        var s = new().t(0, listOf(a), bytes = 0).state
        s = s.t(1_000, emptyList(), bytes = 5_000).state   // left during this interval
        assertEquals(5_000L, s.usedBytes)
        s = s.t(2_000, emptyList(), bytes = 9_000).state   // nobody since: ignored
        assertEquals(5_000L, s.usedBytes)
    }

    @Test fun manualModeStillCountsWithoutClientList() {
        var s = new(tracks = false).t(0, null, bytes = 0).state
        s = s.t(1_000, null, bytes = 7_000).state
        assertEquals(7_000L, s.usedBytes)
    }

    // ---- Unkick ----

    @Test fun unkickLetsGuestBackWithRemainingTime() {
        var s = new().t(0, listOf(a, b)).state
        s = SessionRules.kick(s, a.mac)
        val beforeExpiry = s.guests.first { it.mac == a.mac.lowercase() }.expiresAtMs
        s = SessionRules.unkick(s, a.mac, 10_000, rules)
        val g = s.guests.first { it.mac == a.mac.lowercase() }
        assertEquals(GuestStatus.AWAY, g.status)
        assertEquals(beforeExpiry, g.expiresAtMs)
        assertTrue(a.mac.lowercase() !in s.blockedMacs)
        s = s.t(11_000, listOf(a, b)).state
        assertEquals(GuestStatus.CONNECTED, s.guests.first { it.mac == a.mac.lowercase() }.status)
    }

    @Test fun unkickAfterTimeUpGivesTwoMoreMinutes() {
        var s = new().t(0, listOf(a)).state
        s = s.copy(deadlineMs = 60 * 60_000L)
        s = s.t(5 * 60_000L, listOf(a)).state             // A's own 5 min ran out
        assertEquals(GuestStatus.TIME_UP, s.guests.single().status)
        s = SessionRules.unkick(s, a.mac, 6 * 60_000L, rules)
        assertEquals(6 * 60_000L + rules.extendMs, s.guests.single().expiresAtMs)
        assertTrue(s.blockedMacs.isEmpty())
    }

    @Test fun guestLeavingEmitsEffect() {
        var s = new().t(0, listOf(a)).state
        val r = s.t(1_000, emptyList())
        assertTrue(r.effects.contains(Effect.GuestLeft(a.mac.lowercase())))
    }
}
