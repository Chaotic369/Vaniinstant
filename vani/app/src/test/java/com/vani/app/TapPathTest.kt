package com.vani.app

import com.vani.app.data.Step
import com.vani.app.data.StepType
import com.vani.app.data.Target
import com.vani.app.executor.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** The tap path end to end over a fake screen: which method is used, where it lands, and the last-moment check. */
class TapPathTest {
    private class Screen(var root: UiNode, val onTap: (Int, Int) -> Unit = { _, _ -> }, var web: Boolean = false) : ScreenDriver {
        val taps = mutableListOf<Pair<Int, Int>>()
        override suspend fun root(): UiNode? = root
        override suspend fun currentPackage() = if (web) "com.android.chrome" else "com.test"
        override suspend fun screenSize() = 1000 to 2000
        override suspend fun tapAt(x: Int, y: Int): Boolean { taps += x to y; onTap(x, y); return true }
        override suspend fun longPressAt(x: Int, y: Int) = false
        override suspend fun swipe(direction: String, gentle: Boolean) = false
        override suspend fun back() = false
        override suspend fun launch(packageName: String) = true
        override suspend fun pause(ms: Long) {}
    }
    /** A button whose own click action swaps the screen. */
    private class Btn(val label: String, override val bounds: Bounds, val onClick: () -> Unit, override val clickable: Boolean = true) : UiNode {
        var clicks = 0
        override val viewId: String? = null
        override val text: String? get() = label
        override val contentDesc: String? = null
        override val editable = false; override val password = false; override val scrollable = false
        override val children: List<UiNode> = emptyList()
        override fun click(): Boolean { clicks++; onClick(); return true }
        override fun longClick() = false
        override fun setText(value: String) = false
        override fun scroll(forward: Boolean) = false
    }
    private class Plain(override val bounds: Bounds, override val children: List<UiNode>, override val contentDesc: String? = null, override val clickable: Boolean = false) : UiNode {
        override val viewId: String? = null; override val text: String? = null
        override val editable = false; override val password = false; override val scrollable = false
        override fun click() = clickable; override fun longClick() = false
        override fun setText(value: String) = false; override fun scroll(forward: Boolean) = false
    }
    private val tapStep = Step(StepType.TAP, Target(text = "Open"), timeoutMs = 400, retries = 0)

    @Test fun nativeClickableButtonGetsItsOwnClickNotAFingerTap() = runTest {
        lateinit var s: Screen
        val b = Btn("Open", Bounds(100, 500, 300, 600), { s.root = Plain(Bounds(0, 0, 1000, 2000), listOf(Btn("Done", Bounds(0, 0, 50, 50), {}))) })
        s = Screen(Plain(Bounds(0, 0, 1000, 2000), listOf(b)))
        StepExecutor(s, failOnNoEffect = false).runStep(tapStep)
        assertEquals(1, b.clicks); assertTrue(s.taps.isEmpty())
    }
    @Test fun webPageGetsAFingerTapAtTheCentre() = runTest {
        lateinit var s: Screen
        val b = Btn("Open", Bounds(100, 500, 300, 600), {})
        s = Screen(Plain(Bounds(0, 0, 1000, 2000), listOf(b)), onTap = { _, _ -> s.root = Plain(Bounds(0, 0, 1000, 2000), emptyList()) }, web = true)
        StepExecutor(s, failOnNoEffect = false).runStep(tapStep)
        assertEquals(0, b.clicks); assertEquals(listOf(200 to 550), s.taps)
    }
    @Test fun aClickThatChangedNothingIsFollowedByOneRealTap() = runTest {
        lateinit var s: Screen
        val b = Btn("Open", Bounds(100, 500, 300, 600), {})            // click accepted, nothing happens
        s = Screen(Plain(Bounds(0, 0, 1000, 2000), listOf(b)), onTap = { _, _ -> s.root = Plain(Bounds(0, 0, 1000, 2000), emptyList()) })
        StepExecutor(s, failOnNoEffect = false).runStep(tapStep)
        assertEquals(1, b.clicks); assertEquals(listOf(200 to 550), s.taps)
    }
    @Test fun aDialogOnTopOfTheButtonMeansNothingIsTapped() = runTest {
        val b = Btn("Open", Bounds(100, 500, 300, 600), {})
        val dialog = Plain(Bounds(50, 400, 600, 800), emptyList(), contentDesc = "Discard draft?", clickable = true)
        val s = Screen(Plain(Bounds(0, 0, 1000, 2000), listOf(b, dialog)))
        val msg = try { StepExecutor(s, failOnNoEffect = false).runStep(tapStep); "" } catch (e: StepFailure) { e.message ?: "" }
        assertTrue(msg, msg.startsWith("FAILED")); assertEquals(0, b.clicks); assertTrue(s.taps.isEmpty())
    }
}
