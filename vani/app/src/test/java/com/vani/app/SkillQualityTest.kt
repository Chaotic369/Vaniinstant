package com.vani.app

import com.vani.app.assistant.SkillGrade
import com.vani.app.assistant.SkillMeta
import com.vani.app.assistant.SkillQuality
import com.vani.app.data.*
import com.vani.app.data.Target
import com.vani.app.executor.RegionThumb
import org.junit.Assert.*
import org.junit.Test

class SkillQualityTest {
    private fun meta(runs: Int, ok: Int) = SkillMeta(1, "x", 0, runs = runs, ok = ok)
    private fun tap(label: String) = Step(StepType.TAP, Target(text = label))
    private val open = Step(StepType.LAUNCH, value = "com.app")

    @Test fun gradesBySuccessRate() {
        assertEquals(SkillGrade.NEW, meta(0, 0).grade)
        assertEquals(SkillGrade.GOOD, meta(10, 9).grade)
        assertEquals(SkillGrade.FLAGGED, meta(10, 8).grade)
        assertEquals(SkillGrade.FLAGGED, meta(10, 7).grade)
        assertEquals(SkillGrade.DISABLED, meta(10, 6).grade)
    }

    @Test fun fewRunsNeverDisable() {
        assertEquals(SkillGrade.FLAGGED, meta(2, 0).grade)
        assertEquals(SkillGrade.DISABLED, meta(3, 2).grade)
    }

    @Test fun runsUpdateScoreAndTestState() {
        val m = SkillMeta(1, "x", 0, test = "untested").afterRun(true, 100, "", 5)
        assertEquals("passed", m.test); assertEquals(100, m.percent); assertEquals(100L, m.avgMs)
        val bad = m.afterRun(false, 900, "boom", 6)
        assertEquals("passed", bad.test); assertEquals(100L, bad.avgMs); assertEquals("boom", bad.lastError); assertEquals(50, bad.percent)
        assertEquals("failed", SkillMeta(1, "x", 0, test = "untested").afterRun(false, 1, "e", 1).test)
    }

    @Test fun relearningStartsOver() {
        val m = meta(5, 1).relearned("y")
        assertEquals(0, m.runs); assertEquals(SkillGrade.NEW, m.grade); assertEquals("untested", m.test); assertEquals(2, m.version); assertEquals("y", m.name)
    }

    @Test fun onlyProvenNotesAreKept() {
        assertTrue(SkillQuality.confirmed("Tap on Settings via text"))
        assertTrue(SkillQuality.confirmed("Typed the saved PIN on the keypad, the keypad closed; success is not verified"))
        for (n in listOf("Tap (screen did not visibly change - NOT confirmed)", "UNCONFIRMED: no", "FAILED: no",
            "Typed the saved PIN on the keypad, the keypad is still showing", "Already at the end; nothing more to scroll down"))
            assertFalse(n, SkillQuality.confirmed(n))
    }

    @Test fun harmlessSkillsMayBeTested() {
        assertNull(SkillQuality.testBlocker("open wifi page", listOf(open, tap("Network"), tap("Wi-Fi")), emptyMap()))
        val search = listOf(open, Step(StepType.SET_TEXT, Target(viewId = "com.app:id/search_box"), "{q}"), Step(StepType.SUBMIT))
        assertNull(SkillQuality.testBlocker("find songs", search, mapOf("q" to "lofi")))
    }

    @Test fun skillsThatWouldActTwiceAreNotTested() {
        fun blocked(name: String, vararg s: Step) = assertNotNull(name, SkillQuality.testBlocker(name, listOf(open, *s), emptyMap()))
        blocked("tell mom", tap("Send"))
        blocked("torch", Step(StepType.SYSTEM, value = "flashlight=toggle"))
        blocked("pin", Step(StepType.ENTER_PIN))
        blocked("clean up", tap("Delete"))
        blocked("music", tap("Play"))
        blocked("light", tap("Unlock editor"))
        blocked("thing", Step(StepType.TAP, Target(relX = .5f, relY = .5f)))
        blocked("chat", Step(StepType.SET_TEXT, Target(text = "Type a reply here"), "hi"), Step(StepType.SUBMIT))
        blocked("needs value", tap("{who}"))
    }

    @Test fun testThatCouldNotStartIsNotScored() {
        val steps = listOf(open, tap("Network"), tap("Wi-Fi"))
        assertTrue(SkillQuality.neverStarted(steps, 1, "Step 2 (Tap) failed: Could not find text=\"Network\""))
        assertFalse(SkillQuality.neverStarted(steps, 2, "Step 3 (Tap) failed: Could not find text=\"Wi-Fi\""))
        assertFalse(SkillQuality.neverStarted(steps, 1, "Step 2 (Tap) failed: had no visible effect"))
    }

    @Test fun picturesAreDroppedWhereInputsChangeTheScreen() {
        val steps = listOf(tap("Menu").copy(thumb = "a"), tap("{who}").copy(thumb = "b"), tap("Info").copy(thumb = "c"))
        assertEquals(listOf("a", null, null), SkillQuality.dropInputThumbs(steps).map { it.thumb })
    }

    @Test fun editedStepLosesItsPicture() {
        val old = listOf(tap("Menu").copy(thumb = "a"), tap("Info").copy(thumb = "b"))
        val new = listOf(old[0], old[1].copy(target = Target(text = "Help")))
        assertEquals(listOf("a", null), SkillQuality.keepLearned(old, new).map { it.thumb })
    }

    @Test fun regionPictureToleratesACursorButNotANewPage() {
        fun pic(changed: Int) = RegionThumb.encode(IntArray(256) { if (it < changed) -1 else 0xFF000000.toInt() })!!
        assertTrue(RegionThumb.same(pic(0), pic(4)))
        assertFalse(RegionThumb.same(pic(0), pic(80)))
        assertFalse(RegionThumb.same(pic(0), "junk"))
        assertNull(RegionThumb.encode(IntArray(3)))
        val r = RegionThumb.region(1070, 10, 1080, 2400)
        assertEquals(1080, r.r); assertEquals(0, r.t); assertEquals(432, r.b)
    }
}
