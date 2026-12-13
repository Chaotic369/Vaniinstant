package com.vani.app

import com.vani.app.data.SpeedLog
import com.vani.app.data.SpeedLog.Stage
import kotlinx.coroutines.runBlocking
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class SpeedLogTest {
    private var now = 1_000L
    @Before fun setUp() { now = 1_000L; SpeedLog.clock = { now }; SpeedLog.enabled = true; SpeedLog.reset() }
    @After fun tearDown() { SpeedLog.clock = { System.currentTimeMillis() }; SpeedLog.reset() }

    @Test fun lineHasTheSpecFields() {
        SpeedLog.beginRun("gemini")
        SpeedLog.setLane("fast"); SpeedLog.setScreen(SpeedLog.Screen.WEB); SpeedLog.nextStep()
        SpeedLog.record(Stage.VERIFY, 38, "CONFIRMED")
        val l = SpeedLog.line(SpeedLog.entries().last())
        for (k in listOf("\"t\":", "\"run\":\"r1\"", "\"action\":1", "\"step\":1", "\"stage\":\"verify\"", "\"ms\":38", "\"lane\":\"fast\"", "\"screen\":\"web\"", "\"result\":\"CONFIRMED\"")) assertTrue("$k in $l", l.contains(k))
        assertFalse(l.contains("note"))
    }

    @Test fun defaultsStillAppearInTheLine() {
        SpeedLog.record(Stage.WAIT, 5)   // lane n/a, screen native, step 0 are all defaults
        val l = SpeedLog.line(SpeedLog.entries().last())
        for (k in listOf("\"step\":0", "\"lane\":\"n/a\"", "\"screen\":\"native\"")) assertTrue("$k in $l", l.contains(k))
        assertFalse(l.contains("null"))
    }

    @Test fun heardTextIsMaskedAndShort() {
        SpeedLog.beginRun("local", "my pin is 4821 and token ghp_abcdefghijklmnopqrstuvwx " + "x".repeat(200))
        val run = SpeedLog.entries().first { it.stage == Stage.RUN }
        assertFalse(run.note!!.contains("4821")); assertFalse(run.note!!.contains("ghp_"))
        assertTrue(run.note!!.length <= SpeedLog.NOTE_MAX)
    }

    @Test fun measureRecordsEvenWhenItThrows() = runBlocking {
        SpeedLog.beginRun("local")
        try { SpeedLog.measure<Unit>(Stage.RESOLVE) { error("boom") }; fail("should throw") } catch (e: IllegalStateException) { }
        val e = SpeedLog.entries().last()
        assertEquals(Stage.RESOLVE, e.stage); assertEquals("FAILED", e.result)
    }

    @Test fun measureReturnsTheValueAndAResult() = runBlocking {
        SpeedLog.beginRun("local")
        val v = SpeedLog.measure(Stage.HIT_TEST, { r: String? -> if (r != null) "BLOCKED" else null }) { "refused" }
        assertEquals("refused", v); assertEquals("BLOCKED", SpeedLog.entries().last().result)
    }

    @Test fun idleGapStartsANewRun() {
        SpeedLog.record(Stage.TOTAL, 10); val a = SpeedLog.currentRun()
        now += 5_000; SpeedLog.record(Stage.TOTAL, 10); assertEquals(a, SpeedLog.currentRun())
        now += SpeedLog.RUN_GAP_MS + 1; SpeedLog.record(Stage.TOTAL, 10); assertNotEquals(a, SpeedLog.currentRun())
    }

    @Test fun percentilesAreNearestRank() {
        val v = (1..100).map { it.toLong() }
        assertEquals(50L, SpeedLog.percentile(v, 50)); assertEquals(95L, SpeedLog.percentile(v, 95))
        assertEquals(7L, SpeedLog.percentile(listOf(7L), 95)); assertEquals(0L, SpeedLog.percentile(emptyList(), 50))
    }

    @Test fun reportUsesOnlyTheLastRuns() {
        repeat(60) { i -> SpeedLog.beginRun("local"); SpeedLog.record(Stage.GESTURE, if (i < 10) 5000L else 20L); now += 1 }
        val g = SpeedLog.report(50).first { it.stage == Stage.GESTURE }
        assertEquals(50, g.n); assertEquals(20L, g.p95)   // the 10 slow, old runs are outside the window
    }

    @Test fun runSummarySumsPerStage() {
        SpeedLog.beginRun("gemini"); val run = SpeedLog.currentRun()
        SpeedLog.record(Stage.TREE_READ, 30); SpeedLog.record(Stage.TREE_READ, 20); SpeedLog.record(Stage.TOTAL, 400, "UNCONFIRMED")
        val s = SpeedLog.runSummary(run)!!
        assertEquals(50L, s.sums[Stage.TREE_READ]); assertEquals("UNCONFIRMED", s.result); assertEquals("gemini", s.brain)
    }

    @Test fun ringBufferIsBounded() {
        repeat(SpeedLog.MAX_ENTRIES + 50) { SpeedLog.record(Stage.WAIT, 1) }
        assertEquals(SpeedLog.MAX_ENTRIES, SpeedLog.entries().size)
    }

    @Test fun fileSurvivesARestart() {
        val f = File.createTempFile("speed", ".jsonl"); f.delete()
        SpeedLog.attachFile(f); SpeedLog.beginRun("local"); SpeedLog.record(Stage.OCR, 123, "x")
        SpeedLog.reset(); SpeedLog.attachFile(f)
        assertTrue(SpeedLog.entries().any { it.stage == Stage.OCR && it.ms == 123L })
        f.delete()
    }

    @Test fun disabledRecordsNothing() { SpeedLog.enabled = false; SpeedLog.record(Stage.TOTAL, 5); assertTrue(SpeedLog.entries().isEmpty()) }

    @Test fun emptyReportSaysSo() { assertTrue(SpeedLog.reportText().startsWith("No timings")) }
}
