package com.vani.app

import com.vani.app.data.Target
import com.vani.app.executor.*
import org.junit.Assert.*
import org.junit.Test

class PNode(
    override val text: String? = null, override val contentDesc: String? = null, override val viewId: String? = null,
    override val bounds: Bounds, override val children: List<UiNode> = emptyList(),
    override val clickable: Boolean = false, override val enabled: Boolean = true,
) : UiNode {
    override val editable = false
    override val password = false
    override val scrollable = false
    override fun click() = clickable
    override fun longClick() = false
    override fun setText(value: String) = false
    override fun scroll(forward: Boolean) = false
}

class TapPlanTest {
    private val size = 1000 to 2000
    private fun btn(text: String, l: Int, t: Int, r: Int, b: Int, id: String? = null) = PNode(text = text, viewId = id, bounds = Bounds(l, t, r, b), clickable = true)
    private fun match(n: UiNode, how: String = "text") = Match(n, n.bounds.cx, n.bounds.cy, how)
    private fun tgt(s: String) = Target(text = s, contentDesc = s)

    // ---- method ----
    @Test fun nativeClickableNodeIsClickedWithItsOwnAction() {
        assertEquals(TapPlan.Method.NODE_CLICK, TapPlan.method(false, match(btn("Send", 0, 0, 200, 100))))
    }
    @Test fun webPositionAndNonClickableUseAFingerTap() {
        val b = btn("Send", 0, 0, 200, 100)
        assertEquals(TapPlan.Method.COORDINATE, TapPlan.method(true, match(b)))
        assertEquals(TapPlan.Method.COORDINATE, TapPlan.method(false, match(b, "position")))
        assertEquals(TapPlan.Method.COORDINATE, TapPlan.method(false, match(PNode(text = "Send", bounds = Bounds(0, 0, 200, 100)))))
        assertEquals(TapPlan.Method.COORDINATE, TapPlan.method(false, match(PNode(text = "Send", bounds = Bounds(0, 0, 200, 100), clickable = true, enabled = false))))
        assertEquals(TapPlan.Method.COORDINATE, TapPlan.method(false, Match(null, 5, 5, "position")))
    }

    // ---- aim ----
    @Test fun aimIsTheCentreOfTheVisiblePart() {
        val b = btn("Send", 100, 1900, 300, 2100)           // runs off the bottom of the screen
        val root = PNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(b))
        val (x, y) = TapPlan.aim(root, match(b), size, Int.MAX_VALUE)
        assertEquals(200, x); assertEquals(1950, y)
    }
    @Test fun aimStaysAboveTheKeyboard() {
        val b = btn("Send", 100, 1000, 300, 1400)
        val root = PNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(b))
        val (_, y) = TapPlan.aim(root, match(b), size, 1200)
        assertEquals(1100, y)
    }
    @Test fun aLabelInsideABiggerBoxIsAimedAtThePartInsideTheBox() {
        val label = PNode(text = "Reply", bounds = Bounds(100, 500, 500, 600))
        val box = PNode(bounds = Bounds(0, 450, 300, 650), clickable = true, children = listOf(label))   // box ends at x=300
        val root = PNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(box))
        val (x, _) = TapPlan.aim(root, match(label), size, Int.MAX_VALUE)
        assertEquals(200, x)
    }
    @Test fun positionTargetsKeepTheirPoint() {
        val n = PNode(bounds = Bounds(0, 0, 100, 100))
        assertEquals(30 to 40, TapPlan.aim(null, Match(n, 30, 40, "position"), size, Int.MAX_VALUE))
    }

    // ---- hit test ----
    @Test fun targetOnTopIsTapped() {
        val b = btn("Send", 100, 500, 300, 600)
        val root = PNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(b))
        assertNull(TapPlan.hitTest(root, tgt("Send"), match(b), 200, 550, size))
    }
    @Test fun aDialogOverTheTargetStopsTheTap() {
        val b = btn("Send", 100, 500, 300, 600)
        val dialog = PNode(contentDesc = "Discard draft?", bounds = Bounds(50, 400, 600, 800), clickable = true)
        val root = PNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(b, dialog))   // drawn after = on top
        val r = TapPlan.hitTest(root, tgt("Send"), match(b), 200, 550, size)
        assertNotNull(r); assertTrue(r!!.startsWith("FAILED")); assertTrue(r.contains("Nothing was tapped"))
    }
    @Test fun anElementThatMovedStopsTheTap() {
        val old = btn("Send", 100, 500, 300, 600)
        val other = btn("Delete", 100, 500, 300, 600)
        val moved = btn("Send", 100, 900, 300, 1000)
        val root = PNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(other, moved))
        assertNotNull(TapPlan.hitTest(root, tgt("Send"), match(old), 200, 550, size))
    }
    @Test fun somethingInsideTheTargetIsPartOfIt() {
        val icon = PNode(contentDesc = "3 new", bounds = Bounds(150, 520, 250, 580))
        val b = PNode(text = "Inbox", bounds = Bounds(100, 500, 300, 600), clickable = true, children = listOf(icon))
        val root = PNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(b))
        assertNull(TapPlan.hitTest(root, tgt("Inbox"), match(b), 200, 550, size))
    }
    @Test fun idMatchCounts() {
        val b = PNode(viewId = "app:id/send", bounds = Bounds(100, 500, 300, 600), clickable = true)
        val root = PNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(b))
        assertNull(TapPlan.hitTest(root, Target(viewId = "app:id/send"), match(b, "id"), 200, 550, size))
    }
    @Test fun whatCannotBeJudgedIsLetThrough() {
        val b = btn("Send", 100, 500, 300, 600)
        val dialog = PNode(contentDesc = "Discard draft?", bounds = Bounds(50, 400, 600, 800), clickable = true)
        val root = PNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(b, dialog))
        assertNull(TapPlan.hitTest(root, Target(relX = .2f, relY = .27f), match(b, "position"), 200, 550, size))   // position only
        assertNull(TapPlan.hitTest(root, Target(), match(b), 200, 550, size))                                        // no label, no id
        assertNull(TapPlan.hitTest(null, tgt("Send"), match(b), 200, 550, size))                                     // screen not readable
    }
    @Test fun bigBackgroundsDoNotCount() {
        val b = btn("Send", 100, 500, 300, 600)
        val bg = PNode(contentDesc = "Main page", bounds = Bounds(0, 0, 1000, 2000))
        val root = PNode(bounds = Bounds(0, 0, 1000, 2000), children = listOf(b, bg))
        assertNull(TapPlan.hitTest(root, tgt("Send"), match(b), 200, 550, size))
    }
}
