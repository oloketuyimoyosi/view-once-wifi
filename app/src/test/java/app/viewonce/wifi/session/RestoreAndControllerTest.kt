package app.viewonce.wifi.session

import app.viewonce.wifi.hotspot.Client
import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.hotspot.ManualBackend
import app.viewonce.wifi.storage.InMemorySessionStore
import app.viewonce.wifi.storage.SessionRecord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RestoreAndControllerTest {
    private val original = HotspotConfig("Home", "home-password")
    private val temp = HotspotConfig("ViewOnce_1111", "tempPASSWORD")

    private fun TestScope.settle() { advanceTimeBy(60_000); runCurrent() }

    private fun record(backendId: String = "test") = SessionRecord(original, temp, 0, backendId)

    // ---- RestoreManager ----

    @Test fun crashMidSessionRestoresOnNextLaunch() = runTest {
        val backend = TestBackend(systemConfig = temp)
        val store = InMemorySessionStore(original, record())
        val rm = RestoreManager(store, { backend }, sleep = {})
        assertEquals(RestoreResult.Restored, rm.restoreIfNeeded())
        assertEquals(original, backend.systemConfig)
        assertNull(store.record)
    }

    @Test fun restoreTwiceIsIdempotent() = runTest {
        val backend = TestBackend(systemConfig = temp)
        val store = InMemorySessionStore(original, record())
        val rm = RestoreManager(store, { backend }, sleep = {})
        rm.restoreIfNeeded()
        assertEquals(RestoreResult.AlreadyClean, rm.restoreIfNeeded())
        assertEquals(1, backend.applyCalls)
    }

    @Test fun transientFailuresAreRetriedWithBackoff() = runTest {
        val backend = TestBackend(systemConfig = temp).apply { failApplies = 3 }
        val sleeps = mutableListOf<Long>()
        val rm = RestoreManager(InMemorySessionStore(original, record()), { backend }, sleep = { sleeps += it })
        assertEquals(RestoreResult.Restored, rm.restoreIfNeeded())
        assertEquals(listOf(1_000L, 2_000L, 4_000L), sleeps)
    }

    @Test fun backendDiesMidSessionKeepsRecordUntilItReturns() = runTest {
        val backend = TestBackend(systemConfig = temp).apply { available = false }
        val store = InMemorySessionStore(original, record())
        val rm = RestoreManager(store, { backend }, sleep = {})
        val r = rm.restoreIfNeeded()
        assertTrue(r is RestoreResult.Failed)
        assertNotNull("record must survive a failed restore", store.record)
        backend.available = true // e.g. Shizuku restarted
        assertEquals(RestoreResult.Restored, rm.restoreIfNeeded())
        assertEquals(original, backend.systemConfig)
    }

    @Test fun rebootRestoresWithoutRestartingHotspot() = runTest {
        val backend = TestBackend(systemConfig = temp)
        val rm = RestoreManager(InMemorySessionStore(original, record()), { backend }, sleep = {})
        rm.restoreIfNeeded(restartHotspot = false)
        assertEquals(original, backend.systemConfig)
        assertEquals(0, backend.startCalls)
    }

    @Test fun manualRecordNeedsUser() = runTest {
        val store = InMemorySessionStore(original, record(ManualBackend.ID))
        val rm = RestoreManager(store, { ManualBackend() }, sleep = {})
        assertEquals(RestoreResult.NeedsManual(original), rm.restoreIfNeeded())
        assertNotNull(store.record)
        rm.confirmManualRestore()
        assertNull(store.record)
    }

    // ---- SessionController ----

    private class Harness(scope: TestScope, val backend: TestBackend = TestBackend()) {
        val store = InMemorySessionStore(original = HotspotConfig("Home", "home-password"))
        val rm = RestoreManager(store, { backend }, sleep = {})
        val controller = SessionController(
            scope = scope.backgroundScope,
            store = store,
            restoreManager = rm,
            selectBackend = { backend },
            rules = { RulesConfig(spikeEnabled = false) },
            ssidPrefix = { "ViewOnce" },
            clock = { scope.testScheduler.currentTime },
        )
    }

    @Test fun recordIsPersistedBeforeHotspotChanges() = runTest {
        val h = Harness(this)
        h.controller.start(SessionPlan("quick", 2, 15, 1))
        runCurrent()
        val rec = h.store.record
        assertNotNull(rec)
        assertEquals("Home", rec!!.original.ssid)
        assertEquals(rec.temp, h.backend.systemConfig)
        assertNotEquals("Home", h.backend.systemConfig.ssid)
        assertEquals(1, h.backend.systemConfig.maxClients)
    }

    @Test fun fullSessionTimesOutAndRestores() = runTest {
        val h = Harness(this)
        h.controller.start(SessionPlan("quick", 2, 15, 2))
        runCurrent()
        assertTrue(h.controller.state.value is HostState.Live)
        h.backend.clients.value = listOf(Client("aa:00:00:00:00:01"))
        advanceTimeBy(3_000)
        val live = h.controller.state.value as HostState.Live
        assertEquals(1, live.session.connectedCount)
        advanceTimeBy(2 * 60_000L + 2_000)
        settle()
        val done = h.controller.state.value
        assertTrue("was $done", done is HostState.Done)
        assertEquals(EndReason.TIME_UP, (done as HostState.Done).summary!!.reason)
        assertEquals("Home", h.backend.systemConfig.ssid)
        assertNull(h.store.record)
        assertEquals(1, h.store.historyList.size)
    }

    @Test fun endForEveryoneRestoresImmediately() = runTest {
        val h = Harness(this)
        h.controller.start(SessionPlan("data", 5, 30, 1))
        runCurrent()
        h.controller.endForEveryone()
        settle()
        assertTrue(h.controller.state.value is HostState.Done)
        assertEquals("Home", h.backend.systemConfig.ssid)
    }

    @Test fun kickBlocksOnBackend() = runTest {
        val h = Harness(this)
        h.controller.start(SessionPlan("data", 5, 30, 2))
        runCurrent()
        h.backend.clients.value = listOf(Client("aa:00:00:00:00:01"), Client("aa:00:00:00:00:02"))
        advanceTimeBy(2_000)
        h.controller.kick("aa:00:00:00:00:01")
        runCurrent()
        assertEquals(listOf("aa:00:00:00:00:01"), h.backend.blocked)
        val live = h.controller.state.value as HostState.Live
        assertEquals(GuestStatus.KICKED, live.session.guests.first { it.mac == "aa:00:00:00:00:01" }.status)
        h.controller.endForEveryone(); settle()
    }

    @Test fun addGuestSlotRaisesMaxClientsOnHotspot() = runTest {
        val h = Harness(this)
        h.controller.start(SessionPlan("data", 5, 30, 2))
        runCurrent()
        h.controller.addGuestSlot()
        runCurrent()
        assertEquals(3, h.backend.systemConfig.maxClients)
        h.controller.endForEveryone(); settle()
    }

    @Test fun backendDyingMidSessionSurfacesRestoreFailure() = runTest {
        val h = Harness(this)
        h.controller.start(SessionPlan("data", 5, 30, 1))
        runCurrent()
        h.backend.available = false
        h.controller.endForEveryone()
        settle()
        val s = h.controller.state.value
        assertTrue("was $s", s is HostState.RestoreFailed)
        assertNotNull(h.store.record)
        h.backend.available = true
        h.controller.retryRestore()
        settle()
        assertTrue(h.controller.state.value is HostState.Done)
        assertEquals("Home", h.backend.systemConfig.ssid)
    }

    @Test fun startFailureRollsBack() = runTest {
        val h = Harness(this)
        h.backend.failApplies = 1 // first apply (temp) fails, restore succeeds
        h.controller.start(SessionPlan("data", 5, 30, 1))
        settle()
        assertTrue(h.controller.state.value is HostState.StartFailed)
        assertNull(h.store.record)
        assertEquals("Home", h.backend.systemConfig.ssid)
    }

    // ---- Hangs, cancel, custom names ----

    @Test fun hungBackendEndsInErrorNotEndlessSpinner() = runTest {
        val h = Harness(this)
        h.backend.hangNextApply = true // temp apply never returns; the restore afterwards works
        h.controller.start(SessionPlan("data", 5, 30, 1))
        runCurrent()
        assertTrue(h.controller.state.value is HostState.Starting)
        advanceTimeBy(SessionController.START_TIMEOUT_MS + 1_000)
        settle()
        val s = h.controller.state.value
        assertTrue("was $s", s is HostState.StartFailed)
        assertEquals("Home", h.backend.systemConfig.ssid)
        assertNull(h.store.record)
    }

    @Test fun cancelBeforeAnythingChangedJustDropsRecord() = runTest {
        val h = Harness(this)
        h.backend.hangCapabilities = true // stuck "Connecting to …"
        h.controller.start(SessionPlan("data", 5, 30, 1))
        runCurrent()
        h.controller.cancelStart()
        settle()
        assertEquals(HostState.Idle, h.controller.state.value)
        assertNull(h.store.record)
        assertEquals(0, h.backend.applyCalls)
    }

    @Test fun cancelAfterApplyStartedRestoresOriginal() = runTest {
        val h = Harness(this)
        h.backend.hangNextApply = true // stuck "Creating a temporary network"
        h.controller.start(SessionPlan("data", 5, 30, 1))
        runCurrent()
        h.controller.cancelStart()
        settle()
        assertEquals(HostState.Idle, h.controller.state.value)
        assertEquals("Home", h.backend.systemConfig.ssid)
        assertNull(h.store.record)
    }

    @Test fun customTemporaryNameAndPasswordAreUsed() = runTest {
        val h = Harness(this)
        h.controller.start(SessionPlan("data", 5, 30, 2), HotspotConfig("BusPark_Guest", "letmein123"))
        runCurrent()
        assertEquals("BusPark_Guest", h.backend.systemConfig.ssid)
        assertEquals("letmein123", h.backend.systemConfig.passphrase)
        assertEquals(2, h.backend.systemConfig.maxClients)
        h.controller.endForEveryone(); settle()
    }

    @Test fun temporaryNameSameAsOwnIsRejected() = runTest {
        val h = Harness(this)
        h.controller.start(SessionPlan("data", 5, 30, 1), HotspotConfig("Home", "letmein123"))
        settle()
        assertTrue(h.controller.state.value is HostState.StartFailed)
        assertEquals(0, h.backend.applyCalls)
    }

    // ---- Accurate metering + unkick ----

    @Test fun meteringModeIsOnDuringSessionAndRestoredAfter() = runTest {
        val h = Harness(this)
        h.controller.start(SessionPlan("data", 5, 30, 1))
        runCurrent()
        assertEquals(listOf(true), h.backend.metering)
        h.controller.endForEveryone(); settle()
        assertEquals(listOf(true, false), h.backend.metering)
    }

    @Test fun crashRecoveryAlsoRestoresMetering() = runTest {
        val backend = TestBackend(systemConfig = temp)
        val rm = RestoreManager(InMemorySessionStore(original, record()), { backend }, sleep = {})
        rm.restoreIfNeeded()
        assertEquals(listOf(false), backend.metering)
    }

    @Test fun unkickUnblocksOnBackend() = runTest {
        val h = Harness(this)
        h.controller.start(SessionPlan("data", 5, 30, 2))
        runCurrent()
        h.backend.clients.value = listOf(Client("aa:00:00:00:00:01"))
        advanceTimeBy(2_000)
        h.controller.kick("aa:00:00:00:00:01"); runCurrent()
        h.controller.unkick("aa:00:00:00:00:01"); runCurrent()
        assertEquals(listOf("aa:00:00:00:00:01"), h.backend.unblocked)
        val live = h.controller.state.value as HostState.Live
        assertTrue("aa:00:00:00:00:01" !in live.session.blockedMacs)
        h.controller.endForEveryone(); settle()
    }

    @Test fun turnOffOnEndRestoresDetailsThenSwitchesHotspotOff() = runTest {
        val backend = TestBackend(systemConfig = temp)
        val rm = RestoreManager(InMemorySessionStore(original, record()), { backend }, sleep = {})
        assertEquals(RestoreResult.Restored, rm.restoreIfNeeded(turnOff = true))
        assertEquals(original, backend.systemConfig) // your own name/password are back first
        assertEquals(1, backend.stopCalls)          // then the hotspot is switched off
        assertEquals(0, backend.startCalls)
    }

    @Test fun guestsGet24GhzAndYourBandComesBack() = runTest {
        val backend = TestBackend(systemConfig = HotspotConfig("Home", "home-password", band = 3))
        val store = InMemorySessionStore(original = HotspotConfig("Home", "home-password"))
        val c = SessionController(
            scope = backgroundScope, store = store,
            restoreManager = RestoreManager(store, { backend }, sleep = {}),
            selectBackend = { backend }, rules = { RulesConfig(spikeEnabled = false) },
            ssidPrefix = { "ViewOnce" }, clock = { testScheduler.currentTime },
            guestBand24 = { true },
        )
        c.start(SessionPlan("data", 5, 30, 1))
        runCurrent()
        assertEquals(1, backend.systemConfig.band)          // guest network on 2.4 GHz
        assertEquals(3, store.record!!.original.band)       // your band saved before any change
        c.endForEveryone(); settle()
        assertEquals("Home", backend.systemConfig.ssid)
        assertEquals(3, backend.systemConfig.band)          // and put back afterwards
    }

    @Test fun hotspotStaysOnWhileGuestsSleepAndYourAutoOffComesBack() = runTest {
        val backend = TestBackend(systemConfig = HotspotConfig("Home", "home-password", autoShutdown = true))
        val store = InMemorySessionStore(original = HotspotConfig("Home", "home-password"))
        val c = SessionController(
            scope = backgroundScope, store = store,
            restoreManager = RestoreManager(store, { backend }, sleep = {}),
            selectBackend = { backend }, rules = { RulesConfig(spikeEnabled = false) },
            ssidPrefix = { "ViewOnce" }, clock = { testScheduler.currentTime },
        )
        c.start(SessionPlan("data", 5, 30, 1))
        runCurrent()
        assertEquals(false, backend.systemConfig.autoShutdown)      // no idle auto-off mid-session
        assertEquals(true, store.record!!.original.autoShutdown)
        c.endForEveryone(); settle()
        assertEquals(true, backend.systemConfig.autoShutdown)       // your setting is back
    }
}
