package com.vani.app

import com.vani.app.assistant.LocalBrain
import com.vani.app.assistant.LocalBrain.Next
import com.vani.app.assistant.LocalBrain.State
import org.junit.Assert.*
import org.junit.Test

/** F11: what the small local model sees and says. */
class LocalBrainTest {
    private fun el(i: Int, role: String, label: String?, flags: String = "") =
        "#$i [$role]" + (if (label != null) " \"$label\"" else "") + " id=x$i @0.50,0.${(10 + i) % 90}" + (if (flags.isNotEmpty()) " $flags" else "")

    private fun screen(vararg lines: String) = "app=com.test screen=1080x2400 battery=80%\n" + lines.joinToString("\n") + "\n"

    // ---- screen ----
    @Test fun muchMoreThanTheOldFirst450CharactersIsShown() {
        val lines = (1..60).map { el(it, if (it % 2 == 0) "btn" else "text", "Item number $it") }
        val full = screen(*lines.toTypedArray())
        val old = full.take(450).lines().count { it.startsWith("#") }
        val out = LocalBrain.compactScreen(full)
        val shown = out.lines().count { it.startsWith("btn") || it.startsWith("text") }
        assertTrue("old=$old new=$shown", shown >= 20 && shown > old * 2)
        assertTrue(out.length <= LocalBrain.SCREEN_CHARS + 120)
        assertTrue(out.contains("more elements not shown"))
    }

    @Test fun fieldsAndButtonsComeBeforeLabelsEvenWhenTheyAreFarDown() {
        val lines = (1..50).map { el(it, "text", "Some text $it") } + listOf(el(51, "edit", "Message", "focused,empty"), el(52, "btn", "Send"))
        val out = LocalBrain.compactScreen(screen(*lines.toTypedArray()), maxChars = 500, maxElements = 6)
        assertTrue(out.contains("edit \"Message\" focused,empty"))
        assertTrue(out.contains("btn \"Send\""))
    }

    @Test fun linesAreWholeAndKeepRoleLabelAndFlagsButNotCoordinatesOrIds() {
        val out = LocalBrain.compactScreen(screen(el(1, "switch", "Wi-Fi", "checked"), el(2, "btn", "Save")))
        assertTrue(out.contains("switch \"Wi-Fi\" checked"))
        assertFalse(out.contains("@0."))
        assertFalse(out.contains("id=x"))
        assertTrue(out.lines().first().startsWith("app=com.test"))
    }

    @Test fun unlabelledPicturesAreDroppedDuplicatesMergedPasswordHidden() {
        val out = LocalBrain.compactScreen(screen(el(1, "img", null), el(2, "btn", "OK"), el(3, "btn", "OK"), el(4, "password", "Secret1234")))
        assertEquals(1, out.lines().count { it == "btn \"OK\"" })
        assertFalse(out.contains("img"))
        assertFalse(out.contains("Secret1234"))
        assertTrue(out.contains("password"))
    }

    @Test fun loadingAndNoWindowNotesAreKeptSetOfMarkHintsAreNot() {
        val s = screen(el(1, "btn", "Go")) + "(Page or app is STILL LOADING: do NOT guess.)\n(An annotated Set-of-Mark screenshot with #numbers was attached automatically.)\n"
        val out = LocalBrain.compactScreen(s)
        assertTrue(out.contains("STILL LOADING"))
        assertFalse(out.contains("Set-of-Mark"))
        val none = LocalBrain.compactScreen("app=? screen=1x1\n(no readable window content: the app blocks accessibility, Vani itself is in front. Use look_screen.)")
        assertTrue(none.contains("no readable window"))
        assertEquals("", LocalBrain.compactScreen(""))
    }

    @Test fun labelsWithQuotesAndOcrLinesAreHandled() {
        val s = "app=a screen=1x1\n#1 [btn] \"Say \"hi\" now\" @0.10,0.20\n\"Scanned text\" @0.30,0.40\n"
        val out = LocalBrain.compactScreen(s)
        assertTrue(out.contains("btn \"Say \"hi\" now\""))
        assertTrue(out.contains("text \"Scanned text\""))
    }

    // ---- results ----
    @Test fun resultsAreCutAtASentenceAndKeepTheirStateWord() {
        val long = "UNCONFIRMED: tapped \"Send\" but nothing changed. " + "More detail about the screen. ".repeat(30)
        val out = LocalBrain.compactResult(long, 120)
        assertTrue(out.startsWith("UNCONFIRMED"))
        assertTrue(out.length <= 121)
        assertTrue(out.endsWith("."))
        assertEquals("short", LocalBrain.compactResult("short"))
    }

    @Test fun stateComesFromThePrefixOrFromOk() {
        assertEquals(State.VERIFIED, LocalBrain.state("VERIFIED: opened", true))
        assertEquals(State.ALREADY, LocalBrain.state("ALREADY: it is unlocked", true))
        assertEquals(State.UNCONFIRMED, LocalBrain.state("UNCONFIRMED: no change", true))
        assertEquals(State.FAILED, LocalBrain.state("FAILED: nope", true))
        assertEquals(State.NONE, LocalBrain.state("Tapped Send", true))
        assertEquals(State.FAILED, LocalBrain.state("VERIFIED: x", false))
    }

    @Test fun theModelSeesOkForAnUncheckedResult() {
        assertEquals("OK", LocalBrain.label(State.NONE))
        assertEquals("UNCONFIRMED", LocalBrain.label(State.UNCONFIRMED))
    }

    // ---- turn ----
    @Test fun stepCapIsEightNotFour() {
        val t = LocalBrain.Turn()
        repeat(8) { assertTrue(t.beforeStep() is Next.Go) }
        val stop = t.beforeStep()
        assertTrue(stop is Next.Stop)
        assertTrue((stop as Next.Stop).say.contains("8 steps"))
    }

    @Test fun timeBudgetStopsTheTurn() {
        var now = 0L
        val t = LocalBrain.Turn { now }
        assertTrue(t.beforeStep() is Next.Go)
        now = LocalBrain.MAX_TURN_MS + 1
        assertTrue(t.beforeStep() is Next.Stop)
    }

    @Test fun aRepeatedToolAfterFailureSaysItFailedNeverDone() {
        val t = LocalBrain.Turn()
        t.onToolRequest("tap_element:{Send}")
        t.onToolResult(false, "Could not find Send")
        val s = t.onToolRequest("tap_element:{Send}") as Next.Stop
        assertEquals(LocalBrain.FAILED_TEXT, s.say)
    }

    @Test fun aRepeatedToolAfterProofSaysWhatWasProvedNotABareDone() {
        val t = LocalBrain.Turn()
        t.onToolRequest("launch_app:{Chrome}")
        t.onToolResult(true, "VERIFIED: Chrome is open")
        val s = t.onToolRequest("launch_app:{Chrome}") as Next.Stop
        assertTrue(s.say.contains("repeating myself"))
        assertTrue(s.say.contains("Chrome is open"))
    }

    @Test fun aRepeatedToolWithNoProofDoesNotClaimSuccess() {
        val t = LocalBrain.Turn()
        t.onToolRequest("a:{}"); t.onToolResult(true, "UNCONFIRMED: nothing changed")
        val s = t.onToolRequest("a:{}") as Next.Stop
        assertTrue(s.say.contains("could not confirm"))
        assertFalse(s.say.trim().endsWith("Done."))
    }

    @Test fun twoBadResultsInARowStopButABadThenGoodThenBadDoesNot() {
        val t = LocalBrain.Turn()
        assertTrue(t.onToolResult(false, "FAILED: x") is Next.Go)
        assertTrue(t.onToolResult(true, "UNCONFIRMED: y") is Next.Stop)
        val u = LocalBrain.Turn()
        assertTrue(u.onToolResult(false, "FAILED: x") is Next.Go)
        assertTrue(u.onToolResult(true, "VERIFIED: ok") is Next.Go)
        assertTrue(u.onToolResult(false, "FAILED: x") is Next.Go)
    }

    // ---- words ----
    @Test fun anUnconfirmedResultCannotBeWordedAsSuccess() {
        assertEquals("I tried it but could not confirm it worked.", LocalBrain.guardReply("Done, I opened it.", State.UNCONFIRMED, "UNCONFIRMED: x"))
        assertEquals("I am not sure it went through.", LocalBrain.guardReply("I am not sure it went through.", State.UNCONFIRMED))
        assertEquals("Opened Chrome.", LocalBrain.guardReply("Opened Chrome.", State.VERIFIED))
        assertEquals(LocalBrain.FAILED_TEXT, LocalBrain.guardReply("All set!", State.FAILED))
    }

    @Test fun finalLineUsesTheEvidence() {
        assertEquals("Chrome is open", LocalBrain.finalLine(State.VERIFIED, "VERIFIED: Chrome is open"))
        assertEquals("Done.", LocalBrain.finalLine(State.VERIFIED, "VERIFIED:"))
        assertTrue(LocalBrain.finalLine(State.NONE, "").contains("no proof"))
    }

    // ---- log ----
    @Test fun brainLineNamesTheBrainAndWhatWasHeard() {
        val l = LocalBrain.brainLine("local-llm", "offline mode", "  open   chrome\nnow ")
        assertEquals("brain=local-llm (offline mode) heard=\"open chrome now\"", l)
        assertEquals("brain=gemini heard=\"hi\"", LocalBrain.brainLine("gemini", "", "hi"))
    }
}
