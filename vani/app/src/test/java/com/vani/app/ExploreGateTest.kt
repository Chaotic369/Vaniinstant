package com.vani.app

import com.vani.app.data.Safety
import com.vani.app.data.Step
import com.vani.app.data.StepType
import com.vani.app.data.Target
import com.vani.app.executor.ExploreGate
import org.junit.Assert.*
import org.junit.Test

class ExploreGateTest {
    private fun tap(label: String) = Step(StepType.TAP, Target(text = label))
    private fun exploring() = ExploreGate().apply { heard("tap every button, start with any random one") }

    @Test fun destructiveAndBlindTapsAreRefused() {
        val g = exploring()
        for (l in listOf("Paste", "Delete", "Lock editor", "Send", "")) assertNotNull(l, g.refuse(tap(l), ""))
        assertNotNull(g.refuse(Step(StepType.SET_TEXT, value = "x"), ""))
        assertNull(g.refuse(tap("Zoom in"), ""))
    }

    @Test fun stopsAfterThreeSurprisesUntilANewRequest() {
        val g = exploring()
        repeat(3) { g.result(false) }
        g.heard("continue")
        assertTrue(g.refuse(tap("Zoom in"), "")!!.startsWith("STOPPED"))
        g.heard("open settings")
        assertNull(g.refuse(tap("Delete"), ""))
    }

    @Test fun ordinaryRequestsAreNotGated() {
        val g = ExploreGate()
        for (t in listOf("tap the delete button", "delete all messages", "click OK")) { g.heard(t); assertFalse(t, g.active) }
    }

    @Test fun savedActionRiskIsDestructiveOnly() {
        assertTrue(Safety.isRisky("Delete chat", emptyList()))
        assertFalse(Safety.isRisky("Send hello", listOf(tap("Send"))))
        assertFalse(Safety.isRisky("Note", listOf(Step(StepType.SET_TEXT, value = "please delete this"))))
    }
}
