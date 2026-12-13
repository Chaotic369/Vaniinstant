package com.vani.app

import com.vani.app.assistant.LiveEntry
import com.vani.app.assistant.TurnLog
import org.junit.Assert.*
import org.junit.Test

/** F12: heard / understood / did per request, and the "that was wrong" record. */
class TurnLogTest {
    private fun e(at: Long, kind: String, text: String, ok: Boolean = true) = LiveEntry(at, kind, text, ok)

    private val openChrome = listOf(
        e(100, "you", "open chrome"),
        e(101, "info", "brain=rules (instant command) heard=\"open chrome\""),
        e(150, "action", "Open Chrome · VERIFIED: Chrome is open"),
        e(160, "vani", "Opening Chrome."),
    )

    @Test fun oneRequestIsHeardUnderstoodDidSaid() {
        val t = TurnLog.turns(openChrome).single()
        assertEquals(100L, t.startAt); assertEquals(160L, t.endAt)
        assertEquals("open chrome", t.heard)
        assertEquals("rules", t.brain); assertEquals("instant command", t.reason)
        assertEquals("rules (instant command): Open Chrome", t.understood)
        assertEquals(listOf("Open Chrome · VERIFIED: Chrome is open"), t.did.map { it.text })
        assertEquals("Opening Chrome.", t.said)
        assertTrue(t.ok)
    }

    @Test fun aNewYouStartsANewRequestAndSplitSentencesStayTogether() {
        val l = openChrome + listOf(e(200, "you", "send hi"), e(201, "info", "brain=gemini heard=\"send hi\""), e(202, "you", "to mom"), e(250, "action", "Send · UNCONFIRMED", false))
        val t = TurnLog.turns(l)
        assertEquals(2, t.size)
        assertEquals("send hi to mom", t[1].heard)
        assertEquals("gemini", t[1].brain)
        assertFalse(t[1].ok)
    }

    @Test fun aHiddenLogLineDoesNotSplitASpokenRequest() {
        val l = listOf(e(1, "you", "open"), e(2, "info", "brain=local-llm heard=\"x\""), e(3, "you", "chrome"))
        val t = TurnLog.turns(l)
        assertEquals(1, t.size); assertEquals("open chrome", t[0].heard)
    }

    @Test fun anAnswerWithoutToolsSaysSo() {
        val t = TurnLog.turns(listOf(e(1, "you", "what is 2 plus 2"), e(2, "info", "brain=rules (local math) heard=\"x\""), e(3, "vani", "4"))).single()
        assertTrue(t.understood.contains("answered in words"))
        assertTrue(t.did.isEmpty())
    }

    @Test fun aSavedActionRunIsLinkedByIdAndName() {
        val t = TurnLog.turns(listOf(e(1, "you", "run error"), e(2, "info", "skill=42 Error"), e(3, "action", "Skill: Error · ok"))).single()
        assertEquals(42L, t.skillId); assertEquals("Error", t.skillName)
    }

    @Test fun aReplyWithNoSpokenRequestStillFormsATurn() {
        val t = TurnLog.turns(listOf(e(5, "vani", "Reminder: call mom"))).single()
        assertEquals("", t.heard); assertEquals("Reminder: call mom", t.said)
    }

    @Test fun findsTheRequestByAnyEntryTimeOrItsStart() {
        val l = openChrome + listOf(e(200, "you", "next"), e(210, "vani", "ok"))
        assertEquals(100L, TurnLog.turnAt(l, 150)!!.startAt)
        assertEquals(100L, TurnLog.turnAt(l, 160)!!.startAt)
        assertEquals(200L, TurnLog.turnAt(l, 200)!!.startAt)
        assertEquals(200L, TurnLog.turnAt(l, 210)!!.startAt)
        assertNull(TurnLog.turnAt(l, 999))
    }

    @Test fun aScreenReadBelongsToTheRequestOnlyAroundItsTime() {
        val t = TurnLog.turns(openChrome).single()
        assertTrue(TurnLog.screenFits(t, 155)); assertTrue(TurnLog.screenFits(t, 160 + 30_000))
        assertFalse(TurnLog.screenFits(t, 99)); assertFalse(TurnLog.screenFits(t, 160 + 30_001)); assertFalse(TurnLog.screenFits(t, 0))
    }

    @Test fun theFlagKeepsWhatWasHeardUnderstoodDidAndTheScreen() {
        val t = TurnLog.turns(openChrome + e(120, "info", "skill=7 Chrome")).single()
        val f = TurnLog.flagFor(t, 5000, "btn \"Go\"", "com.android.chrome", "wrong app")
        assertEquals(100L, f.id); assertEquals(5000L, f.flaggedAt)
        assertEquals("open chrome", f.heard); assertEquals(t.understood, f.understood)
        assertEquals(1, f.did.size); assertEquals("btn \"Go\"", f.screen); assertEquals("com.android.chrome", f.screenPkg)
        assertEquals(7L, f.skillId); assertEquals("wrong app", f.note)
    }

    @Test fun patternsCountBrainAndSkillMostFrequentFirst() {
        fun flag(brain: String, skill: String, did: Boolean) = TurnLog.WrongFlag(0, 0, "h", "u", if (did) listOf("a") else emptyList(), "", brain, "", "", 0, skill)
        val p = TurnLog.patterns(listOf(flag("local-llm", "Error", true), flag("local-llm", "", true), flag("gemini", "Error", false)))
        assertEquals("brain: local-llm" to 2, p[0].let { it.first to it.second })
        assertTrue(p.contains("skill: Error" to 2))
        assertTrue(p.contains("answered in words, no action" to 1))
    }

    @Test fun theReportListsEachRequestNewestFirst() {
        fun flag(at: Long, heard: String) = TurnLog.WrongFlag(at, at, heard, "u", listOf("did $heard"), "said", "rules", "btn \"X\"", "pkg")
        val r = TurnLog.report(listOf(flag(1, "first"), flag(2, "second")))
        assertTrue(r.indexOf("second") < r.indexOf("first"))
        assertTrue(r.contains("Heard: second")); assertTrue(r.contains("Did: did second")); assertTrue(r.contains("Screen (pkg):"))
        assertEquals("", TurnLog.report(emptyList()))
    }
}
