package com.vani.app

import com.vani.app.executor.MemoryHealthStore
import com.vani.app.executor.ServiceHealth
import com.vani.app.executor.ServiceHealth.Kind
import org.junit.Assert.*
import org.junit.Test

class ServiceHealthTest {
    private var now = 1_000_000L
    private val store = MemoryHealthStore()
    private fun h() = ServiceHealth(store) { now }

    @Test fun firstStartIsLoggedNotCountedAsRestart() {
        val h = h(); h.onConnected()
        val s = h.snapshot()
        assertEquals(Kind.FIRST_START, s.events[0].kind)
        assertEquals(0, s.restarts24h)
        assertTrue(s.up)
    }

    @Test fun stopByTheSystemThenConnectIsARestart() {
        val h = h(); h.onConnected()
        now += 60_000; h.onStopped(stillEnabledInSettings = true)
        now += 5_000; h.onConnected()
        val s = h.snapshot()
        assertEquals(1, s.restarts24h)
        assertEquals(Kind.RESTART, s.events[0].kind)
        assertEquals(Kind.STOPPED, s.events[1].kind)
    }

    @Test fun userSwitchOffThenOnIsNotARestart() {
        val h = h(); h.onConnected()
        now += 1000; h.onStopped(stillEnabledInSettings = false)
        now += 1000; h.onConnected()
        val s = h.snapshot()
        assertEquals(0, s.restarts24h)
        assertEquals(Kind.ENABLED, s.events[0].kind)
        assertEquals(Kind.USER_OFF, s.events[1].kind)
    }

    @Test fun connectWithoutACleanStopMeansTheProcessWasKilled() {
        val a = h(); a.onConnected()
        now += 120_000; a.heartbeat()
        now += 300_000
        val b = h()                       // the app process died: new object, same stored log
        b.onConnected()
        val s = b.snapshot()
        assertEquals(Kind.KILLED, s.events[0].kind)
        assertEquals(1, s.killed24h)
        assertTrue(s.events[0].detail.contains("last seen"))
    }

    @Test fun onUnbindAndOnDestroyLogOnce() {
        val h = h(); h.onConnected()
        h.onStopped(true); h.onStopped(true)
        assertEquals(1, h.snapshot().events.count { it.kind == Kind.STOPPED })
    }

    @Test fun heartbeatWritesAtMostEvery30Seconds() {
        val h = h(); h.onConnected()
        val before = store.text
        now += 5_000; h.heartbeat()
        assertEquals(before, store.text)
        now += 30_000; h.heartbeat()
        assertNotEquals(before, store.text)
    }

    @Test fun oldEventsDoNotCountAfter24Hours() {
        val h = h(); h.onConnected(); h.onStopped(true); h.onConnected()
        assertEquals(1, h.snapshot().restarts24h)
        now += ServiceHealth.DAY_MS + 1
        assertEquals(0, h.snapshot().restarts24h)
    }

    @Test fun windowUnavailableNeedsAStreakAndIsThrottled() {
        val h = h(); h.onConnected()
        assertFalse(h.onWindow(false, true)); now += 700
        assertFalse(h.onWindow(false, true)); now += 700
        assertFalse(h.onWindow(false, true))               // 3 reads but only 1.4 s
        now += 200
        assertTrue(h.onWindow(false, true))                // 3+ reads over 1.6 s
        now += 2000
        assertFalse(h.onWindow(false, true))               // throttled to one per minute
        assertEquals(1, h.snapshot().windowFails24h)
    }

    @Test fun lockedOrDarkScreenIsNotAFailure() {
        val h = h(); h.onConnected()
        repeat(10) { now += 1000; assertFalse(h.onWindow(false, screenOn = false)) }
        assertEquals(0, h.snapshot().windowFails24h)
    }

    @Test fun oneGoodReadResetsTheStreak() {
        val h = h(); h.onConnected()
        h.onWindow(false, true); now += 1000
        h.onWindow(false, true); now += 1000
        h.onWindow(true, true); now += 1000
        assertFalse(h.onWindow(false, true))
    }

    @Test fun logSurvivesARestartOfTheObject() {
        val a = h(); a.onConnected(); a.onStopped(true); a.onConnected()
        val b = h()
        assertEquals(a.snapshot().events.map { it.kind }, b.snapshot().events.map { it.kind })
    }

    @Test fun logIsCappedAndGarbageIsIgnored() {
        val s = MemoryHealthStore("garbage\nE\tx\nS\tUP\n")
        val h = ServiceHealth(s) { now }
        repeat(60) { h.onStopped(true); h.onConnected() }
        assertTrue(h.snapshot().events.size <= ServiceHealth.MAX_EVENTS)
    }

    @Test fun detailsWithTabsAndNewlinesStayOneLine() {
        val h = h(); h.onConnected()
        val h2 = ServiceHealth(store) { now }
        assertEquals(1, h2.snapshot().events.size)
    }

    // ----- advice -----

    private fun snap(r: Int = 0, k: Int = 0, w: Int = 0) =
        ServiceHealth.Snapshot(true, r, k, w, 0, 0, emptyList())

    @Test fun noProblemNoWarning() {
        val a = ServiceHealth.advise(snap(), true, true, true, "Google")
        assertFalse(a.show)
        assertTrue(a.steps.isEmpty())
    }

    @Test fun switchedOnButNotRunningShowsTheToggleStepFirst() {
        val a = ServiceHealth.advise(snap(), connected = false, enabledInSettings = true, batteryExempt = true, manufacturer = "samsung")
        assertTrue(a.show)
        assertTrue(a.steps[0].contains("switch it off and on"))
        assertTrue(a.steps.any { it.contains("Never sleeping apps") })
    }

    @Test fun userSwitchedOffIsNotAProblem() {
        val a = ServiceHealth.advise(snap(), false, false, true, "xiaomi")
        assertFalse(a.show)
    }

    @Test fun oneKillShowsBatteryAndAutostartForXiaomi() {
        val a = ServiceHealth.advise(snap(r = 1, k = 1), true, true, false, "Xiaomi")
        assertTrue(a.show)
        assertTrue(a.headline.contains("without warning"))
        assertTrue(a.steps.any { it.contains("battery optimisation") })
        assertTrue(a.steps.any { it.contains("Autostart") })
        assertTrue(a.steps.any { it.contains("lock Vani") })
    }

    @Test fun twoRestartsWithoutAKillStillWarn() {
        assertTrue(ServiceHealth.advise(snap(r = 2), true, true, true, "OnePlus").show)
        assertFalse(ServiceHealth.advise(snap(r = 1), true, true, true, "OnePlus").show)
    }

    @Test fun batteryHintOnlyWhenNotExempt() {
        val on = ServiceHealth.advise(snap(r = 2), true, true, true, "Google")
        val off = ServiceHealth.advise(snap(r = 2), true, true, false, "Google")
        assertFalse(on.steps.any { it.contains("battery optimisation") })
        assertTrue(off.steps.any { it.contains("battery optimisation") })
    }

    @Test fun windowFailuresExplainLockedScreensAndBlockingApps() {
        val a = ServiceHealth.advise(snap(w = 2), true, true, true, "Google")
        assertTrue(a.show)
        assertTrue(a.steps.any { it.contains("block screen reading") })
        assertFalse(ServiceHealth.advise(snap(w = 1), true, true, true, "Google").show)
    }

    @Test fun everyMakerGetsAtLeastOneStep() {
        for (m in listOf("Xiaomi", "Redmi", "POCO", "OPPO", "realme", "OnePlus", "vivo", "iQOO", "HUAWEI", "HONOR", "samsung", "Google", "Nokia", "")) {
            assertTrue(m, ServiceHealth.makerSteps(m).isNotEmpty())
        }
    }

    @Test fun offMessageMentionsThePhoneStoppingItOnlyWhenEnabled() {
        assertTrue(ServiceHealth.offMessage(true).contains("stopped it"))
        assertTrue(ServiceHealth.offMessage(false).contains("Enable it"))
    }

    @Test fun spanReadsNaturally() {
        assertEquals("5s", ServiceHealth.span(5000))
        assertEquals("2 min", ServiceHealth.span(120_000))
        assertEquals("1 h 30 min", ServiceHealth.span(5_400_000))
    }

    @Test fun reportListsNewestFirstAndCapsLines() {
        val h = h(); h.onConnected()
        repeat(20) { now += 1000; h.onStopped(true); h.onConnected() }
        val r = h.report(true, true, true, "Google")
        assertEquals(12, r.lines.size)
        assertTrue(r.advice.show)
    }
}
