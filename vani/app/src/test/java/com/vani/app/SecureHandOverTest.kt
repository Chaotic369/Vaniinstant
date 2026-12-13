package com.vani.app

import com.vani.app.data.Step
import com.vani.app.data.StepType
import com.vani.app.data.Target
import com.vani.app.executor.ScreenDriver
import com.vani.app.executor.StepExecutor
import com.vani.app.executor.UiNode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F24: what the engine does on a screen that blocks screenshots. */
class SecureHandOverTest {
    private class Bank(var nodes: List<UiNode>) : ScreenDriver {
        var taps = 0
        var userActs: () -> Unit = {}
        var asked: String? = null
        override suspend fun root(): UiNode = TNode(children = nodes)
        override suspend fun currentPackage() = "bank"
        override suspend fun screenSize() = 1000 to 2000
        override suspend fun tapAt(x: Int, y: Int): Boolean { taps++; return true }
        override suspend fun longPressAt(x: Int, y: Int) = false
        override suspend fun swipe(direction: String, gentle: Boolean) = false
        override suspend fun back() = false
        override suspend fun launch(packageName: String) = false
        override suspend fun pause(ms: Long) {}
        override suspend fun visionBlocked() = true
        override suspend fun tellUser(message: String) { asked = message; userActs() }
    }

    @Test fun aRememberedPositionIsNeverTapped() = runTest {
        val d = Bank(emptyList())
        val err = StepExecutor(d).run(listOf(Step(StepType.TAP, Target(relX = 0.5f, relY = 0.5f), retries = 2)), emptyMap())
        assertTrue(err!!.contains("do this step yourself"))
        assertEquals(0, d.taps)
    }

    @Test fun twoIdenticalLabelsAreRefused() = runTest {
        val d = Bank(listOf(TNode(text = "Pay", bounds = com.vani.app.executor.Bounds(0, 0, 100, 100)),
            TNode(text = "Pay", bounds = com.vani.app.executor.Bounds(0, 200, 100, 300))))
        val err = StepExecutor(d).run(listOf(Step(StepType.TAP, Target(text = "Pay"), timeoutMs = 100)), emptyMap())
        assertTrue(err!!.contains("do this step yourself"))
        assertEquals(0, d.taps)
    }

    @Test fun aSkillContinuesOnlyWhenTheNextScreenShows() = runTest {
        val d = Bank(listOf(TNode(text = "Keypad")))
        d.userActs = { d.nodes = listOf(TNode(text = "Receipt")) }
        val steps = listOf(
            Step(StepType.TAP, Target(relX = 0.5f, relY = 0.5f)),
            Step(StepType.WAIT_UNTIL, Target(text = "Receipt"), value = "Receipt", timeoutMs = 500),
        )
        // The next step has a named target, which is the proof that the user did the handed-over one.
        assertNull(StepExecutor(d).run(steps, emptyMap()))
        assertTrue(d.asked != null)
        assertEquals(0, d.taps)
    }

    @Test fun aSkillStopsWhenTheUserDoesNothing() = runTest {
        val d = Bank(listOf(TNode(text = "Keypad")))
        val steps = listOf(Step(StepType.TAP, Target(relX = 0.5f, relY = 0.5f), expect = "Receipt"))
        assertTrue(StepExecutor(d).run(steps, emptyMap()) != null)
    }
}
