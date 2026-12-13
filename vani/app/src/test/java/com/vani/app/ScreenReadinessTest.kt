package com.vani.app

import com.vani.app.data.Step
import com.vani.app.data.StepType
import com.vani.app.data.Target
import com.vani.app.executor.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** F1: fail fast when Vani is in front or the screen cannot be read. Pure logic first, then the executor over a fake screen with a fake clock. */
class ScreenReadinessTest {

    // ---------- pure logic ----------

    @Test fun onlyStepsThatReadTheScreenNeedOne() {
        val needs = StepType.values().filter { ScreenReadiness.needsScreen(it) }.toSet()
        assertEquals(
            setOf(StepType.TAP, StepType.LONG_PRESS, StepType.HOLD, StepType.SET_TEXT, StepType.ENTER_PIN, StepType.SCROLL, StepType.SWIPE,
                StepType.PINCH, StepType.SELECT_TEXT, StepType.SUBMIT, StepType.WAIT_UNTIL, StepType.IF_PRESENT, StepType.AI_STEP),
            needs,
        )
        // opening an app, going Back, a system action, a fixed wait and URLs must keep working while Vani is in front
        listOf(StepType.LAUNCH, StepType.BACK, StepType.GLOBAL, StepType.SYSTEM, StepType.WAIT, StepType.OPEN_URL, StepType.WEB_SEARCH,
            StepType.ON_ERROR, StepType.SET_VAR, StepType.END).forEach { assertFalse(it.name, ScreenReadiness.needsScreen(it)) }
    }

    @Test fun onlyScreenConditionsReadTheScreen() {
        assertTrue(ScreenReadiness.conditionReadsScreen("Delivered"))
        assertTrue(ScreenReadiness.conditionReadsScreen("!Delivered"))
        assertTrue(ScreenReadiness.conditionReadsScreen("!a=b"))      // negated text that happens to contain "=" is still a screen test (same rule as conditionHolds)
        assertFalse(ScreenReadiness.conditionReadsScreen("name=Raj"))
        assertFalse(ScreenReadiness.conditionReadsScreen("  "))
        assertFalse(ScreenReadiness.conditionReadsScreen(null))
    }

    @Test fun oneEmptyFrameDuringATransitionIsNotUnreadable() {
        val w = ScreenReadiness.NullStreak()
        assertFalse(w.seen(false, 0)); assertFalse(w.seen(true, 100))
        // the count starts again after a good read
        for (t in listOf(200L, 300L, 400L, 500L, 600L)) assertFalse(w.seen(false, t))
    }

    @Test fun manyFastEmptyReadsAreNotEnoughWithoutTime() {
        val w = ScreenReadiness.NullStreak()
        repeat(50) { assertFalse(w.seen(false, it * 5L)) }          // 50 reads in 245 ms
    }

    @Test fun fewSlowEmptyReadsAreNotEnoughWithoutTheCount() {
        val w = ScreenReadiness.NullStreak()
        assertFalse(w.seen(false, 0)); assertFalse(w.seen(false, 2000)); assertFalse(w.seen(false, 4000))   // 3 reads over 4 s
    }

    @Test fun enoughReadsSpanningEnoughTimeTrip() {
        val w = ScreenReadiness.NullStreak()
        var tripped = -1L
        for (t in 0L..2000L step 100L) if (w.seen(false, t)) { tripped = t; break }
        assertEquals(1500L, tripped)
    }

    @Test fun aGoodReadResetsTheStreak() {
        val w = ScreenReadiness.NullStreak()
        for (t in 0L..1400L step 100L) assertFalse(w.seen(false, t))
        assertFalse(w.seen(true, 1500))
        assertFalse(w.seen(false, 1600)); assertFalse(w.seen(false, 1700))
    }

    @Test fun vaniInFrontNeedsTheGraceAndSurvivesIt() = runTest {
        var pauses = 0L; var asks = 0
        // not Vani: one look, no pause
        assertFalse(ScreenReadiness.vaniStaysInFront({ asks++; false }, { pauses += it }))
        assertEquals(1, asks); assertEquals(0L, pauses)
        // Vani, then an app switch finishes inside the grace: not "in front"
        asks = 0; pauses = 0
        assertFalse(ScreenReadiness.vaniStaysInFront({ asks++; asks == 1 }, { pauses += it }))
        assertEquals(2, asks); assertEquals(ScreenReadiness.GRACE_MS, pauses)
        // Vani all the way
        asks = 0; pauses = 0
        assertTrue(ScreenReadiness.vaniStaysInFront({ asks++; true }, { pauses += it }))
        assertEquals(2, asks)
    }

    @Test fun theFailureIsNeverAnActedStepAndSaysWhy() {
        val v = ScreenUnreadable(ScreenReadiness.Why.VANI_IN_FRONT)
        assertTrue(v is StepFailure); assertFalse(v.acted); assertTrue(v.vaniInFront)
        assertTrue(v.message!!.contains("Vani is in front"))
        val u = ScreenUnreadable(ScreenReadiness.Why.UNREADABLE)
        assertFalse(u.vaniInFront)
        assertTrue(u.message!!.contains("cannot read this screen") && u.message!!.contains("locked"))
    }

    // ---------- the executor over a fake screen ----------

    /** A screen whose reads cost 20 ms and whose pauses move a fake clock, so "how long it waited" is exact and instant. */
    private class Sim(var read: () -> UiNode?, var vani: () -> Boolean = { false }, var ocr: Pair<Int, Int>? = null) : ScreenDriver {
        var now = 0L; var rootReads = 0; var ownCalls = 0; var swipes = 0
        val taps = mutableListOf<Pair<Int, Int>>()
        override suspend fun root(): UiNode? { rootReads++; now += 20; return read() }
        override suspend fun ownAppInFront(): Boolean { ownCalls++; return vani() }
        override suspend fun currentPackage() = "com.test"
        override suspend fun screenSize() = 1000 to 2000
        override suspend fun tapAt(x: Int, y: Int): Boolean { taps += x to y; return true }
        override suspend fun longPressAt(x: Int, y: Int) = false
        override suspend fun swipe(direction: String, gentle: Boolean): Boolean { swipes++; return true }
        override suspend fun back() = false
        override suspend fun launch(packageName: String) = true
        override suspend fun pause(ms: Long) { now += ms }
        override suspend fun ocrFind(label: String): Pair<Int, Int>? = ocr
    }

    private fun screenWithOpen(): UiNode = TNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(
        TNode(text = "Open", bounds = Bounds(100, 500, 300, 600), clickable = true, onClick = { true })))

    private fun exec(s: Sim) = StepExecutor(s, clock = { s.now }, failOnNoEffect = false, secretProvider = { "1234" })
    private fun tap(timeout: Long = 5000, retries: Int = 1) = Step(StepType.TAP, Target(text = "Open"), timeoutMs = timeout, retries = retries)

    @Test fun vaniInFrontFailsAtOnceAndNeverRetries() = runTest {
        val s = Sim({ null }, vani = { true })
        val err = runCatching { exec(s).runStep(tap(retries = 3)) }.exceptionOrNull()
        assertTrue(err is ScreenUnreadable); assertTrue((err as ScreenUnreadable).vaniInFront)
        assertEquals(2, s.ownCalls)                               // one look + one after the grace, not once per retry
        assertTrue("waited ${s.now} ms", s.now <= ScreenReadiness.GRACE_MS + 50)
        assertTrue(s.taps.isEmpty())
    }

    @Test fun everyScreenStepFailsFastWhenVaniIsInFront() = runTest {
        val steps = listOf(
            Step(StepType.SCROLL, value = "down"), Step(StepType.SWIPE, value = "up"), Step(StepType.PINCH, value = "in"),
            Step(StepType.SELECT_TEXT, value = "all"), Step(StepType.SUBMIT), Step(StepType.ENTER_PIN),
            Step(StepType.SET_TEXT, value = "hi"), Step(StepType.IF_PRESENT, value = "Delivered"),
            Step(StepType.WAIT_UNTIL, value = "Delivered", timeoutMs = 30_000),
        )
        for (st in steps) {
            val s = Sim({ null }, vani = { true })
            val err = runCatching { exec(s).runStep(st) }.exceptionOrNull()
            assertTrue("${st.type}: $err", err is ScreenUnreadable)
            assertTrue("${st.type} waited ${s.now} ms", s.now <= ScreenReadiness.GRACE_MS + 50)
            assertEquals("${st.type} must not gesture", 0, s.swipes)
            assertTrue(s.taps.isEmpty())
        }
    }

    @Test fun stepsThatNeedNoScreenStillRunWhileVaniIsInFront() = runTest {
        val s = Sim({ null }, vani = { true })
        val e = exec(s)
        assertEquals(null, e.run(listOf(Step(StepType.WAIT, value = "10")), emptyMap()))
        assertEquals(0, s.ownCalls)                               // not even asked
        assertNotNull(e.runStep(Step(StepType.LAUNCH, value = "com.test", timeoutMs = 500)))
    }

    @Test fun anUnreadableScreenStopsAfterAboutOneAndAHalfSecondsNotTheWholeTimeout() = runTest {
        val s = Sim({ null })
        val err = runCatching { exec(s).runStep(tap(timeout = 5000, retries = 2)) }.exceptionOrNull()
        assertTrue(err is ScreenUnreadable); assertFalse((err as ScreenUnreadable).vaniInFront)
        assertTrue("waited ${s.now} ms", s.now in 1500L..2200L)   // before: 5 s per try x 3 tries, then the extra waits
    }

    @Test fun waitUntilWithALongTimeoutAlsoStopsEarly() = runTest {
        val s = Sim({ null })
        val err = runCatching { exec(s).runStep(Step(StepType.WAIT_UNTIL, value = "Delivered", timeoutMs = 30_000)) }.exceptionOrNull()
        assertTrue(err is ScreenUnreadable)
        assertTrue("waited ${s.now} ms", s.now in 1500L..2200L)   // before: up to 30 s
    }

    @Test fun typingAndPinAlsoStopEarly() = runTest {
        for (st in listOf(Step(StepType.SET_TEXT, value = "hi", timeoutMs = 8000), Step(StepType.ENTER_PIN, timeoutMs = 8000))) {
            val s = Sim({ null })
            val err = runCatching { exec(s).runStep(st) }.exceptionOrNull()
            assertTrue("${st.type}: $err", err is ScreenUnreadable)
            assertTrue("${st.type} waited ${s.now} ms", s.now in 1500L..2200L)
        }
    }

    @Test fun oneEmptyFrameThenTheScreenComesBackStillTaps() = runTest {
        var reads = 0
        lateinit var s: Sim
        var clickedAt = -1L
        val ok = TNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(
            TNode(text = "Open", bounds = Bounds(100, 500, 300, 600), clickable = true, onClick = { clickedAt = s.now; true })))
        s = Sim({ if (reads++ < 3) null else ok })                // 3 empty reads (about 300 ms), then readable
        val msg = exec(s).runStep(tap())
        assertTrue(msg, !msg.contains("cannot read"))
        assertTrue("clicked at $clickedAt ms", clickedAt in 0L..800L)   // it tapped as soon as the screen came back
    }

    @Test fun aReadableScreenWithoutTheElementStillWaitsTheFullTimeout() = runTest {
        val s = Sim({ TNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(TNode(text = "Other", bounds = Bounds(0, 0, 50, 50)))) })
        val err = runCatching { exec(s).runStep(tap(timeout = 3000, retries = 0)) }.exceptionOrNull()
        assertTrue(err is StepFailure); assertFalse(err is ScreenUnreadable)
        assertTrue(err!!.message!!.startsWith("Could not find"))
        assertTrue("waited ${s.now} ms", s.now >= 3000L)         // a missing element is not an unreadable screen
    }

    @Test fun theNormalPathCostsOneCheapLookAndNoPause() = runTest {
        val s = Sim({ screenWithOpen() })
        exec(s).runStep(tap())
        assertEquals(1, s.ownCalls)
    }

    @Test fun anUnreadableScreenMayStillBeReadOffAScreenshot() = runTest {
        val s = Sim({ null }, ocr = 200 to 550)
        val msg = exec(s).runStep(tap())
        assertEquals(listOf(200 to 550), s.taps)
        assertTrue(msg, !msg.contains("cannot read"))
    }

    @Test fun neverReadsVanisOwnTextOffAScreenshotWhenVaniComesToFrontMidWait() = runTest {
        var calls = 0
        val s = Sim({ null }, vani = { calls++ >= 1 }, ocr = 200 to 550)   // first look: not Vani; afterwards: Vani
        val err = runCatching { exec(s).runStep(tap()) }.exceptionOrNull()
        assertTrue(err is ScreenUnreadable); assertTrue((err as ScreenUnreadable).vaniInFront)
        assertTrue(s.taps.isEmpty())
    }

    @Test fun anIfOnAnUnreadableScreenStopsTheRunInsteadOfTakingTheElseBranch() = runTest {
        val s = Sim({ null })
        val started = mutableListOf<StepType>()
        val steps = listOf(
            Step(StepType.IF, value = "!Delivered"),                // on a blank read "not visible" would be true
            Step(StepType.WAIT, value = "10"),
            Step(StepType.END_IF),
        )
        val fail = exec(s).run(steps, emptyMap()) { if (it is StepEvent.Started) started += it.step.type }
        assertNotNull(fail); assertTrue(fail!!.contains("cannot read"))
        assertTrue(started.isEmpty())                               // the body never ran
        assertTrue("waited ${s.now} ms", s.now < 2500L)
    }

    @Test fun aVariableIfNeedsNoScreen() = runTest {
        val s = Sim({ null }, vani = { true })
        val ran = mutableListOf<StepType>()
        val steps = listOf(Step(StepType.IF, value = "who=Raj"), Step(StepType.WAIT, value = "10"), Step(StepType.END_IF))
        val fail = exec(s).run(steps, mapOf("who" to "Raj")) { if (it is StepEvent.Started) ran += it.step.type }
        assertNull(fail); assertEquals(listOf(StepType.WAIT), ran)
    }

    @Test fun anUnreadableScreenIsNotSkippedByOnErrorContinue() = runTest {
        val s = Sim({ null }, vani = { true })
        val started = mutableListOf<StepType>()
        val steps = listOf(Step(StepType.ON_ERROR, value = "continue"), tap(), Step(StepType.WAIT, value = "10"))
        val fail = exec(s).run(steps, emptyMap()) { if (it is StepEvent.Started) started += it.step.type }
        assertNotNull(fail); assertTrue(fail!!.startsWith("Step 2 (Tap) failed: Vani is in front"))
        assertEquals(listOf(StepType.ON_ERROR, StepType.TAP), started)    // the later Wait never started
    }

    @Test fun anOrdinaryFailureStillFollowsOnErrorContinue() = runTest {
        val s = Sim({ TNode(bounds = Bounds(0, 0, 1000, 2000)) })
        val started = mutableListOf<StepType>()
        val steps = listOf(Step(StepType.ON_ERROR, value = "continue"), tap(timeout = 200, retries = 0), Step(StepType.WAIT, value = "10"))
        val fail = exec(s).run(steps, emptyMap()) { if (it is StepEvent.Started) started += it.step.type }
        assertNull(fail)
        assertEquals(listOf(StepType.ON_ERROR, StepType.TAP, StepType.WAIT), started)
    }
}
