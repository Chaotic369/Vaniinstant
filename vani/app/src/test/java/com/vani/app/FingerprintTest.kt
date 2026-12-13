package com.vani.app

import com.vani.app.data.Target
import com.vani.app.executor.Bounds
import com.vani.app.executor.Fingerprint
import com.vani.app.executor.Guards
import com.vani.app.executor.Guards.IndexCheck
import com.vani.app.executor.IndexedNode
import com.vani.app.executor.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rows of a list: a name on the left, a button on the right. */
class FingerprintTest {
    private val size = 1000 to 2000
    private fun name(who: String, y: Int) = TNode(text = who, bounds = Bounds(0, y, 600, y + 100))
    private fun button(label: String?, y: Int) = TNode(text = label, bounds = Bounds(800, y, 900, y + 100), clickable = true)
    private fun screen(label: String?, vararg who: String): UiNode =
        TNode(children = who.flatMapIndexed { i, n -> listOf(name(n, 500 + i * 200), button(label, 500 + i * 200)) })

    /** The button in the first row, as it was when the screen was read. */
    private fun entry(label: String, root: UiNode): IndexedNode {
        val all = root.children
        val b = all[1]
        return IndexedNode(2, Target(text = label.ifEmpty { null }), 850, 550, label, false, b.bounds, true,
            Fingerprint.of(b, all, 2000))
    }

    @Test fun repeatedLabelFollowsItsRow() {
        val e = entry("Reply", screen("Reply", "Raja", "Mom"))
        val c = Guards.IndexGuard.check(e, screen("Reply", "Mom", "Raja"), size)
        assertEquals(750, (c as IndexCheck.Moved).cy)
    }

    @Test fun repeatedLabelWhoseRowLeftIsNotTapped() {
        val e = entry("Reply", screen("Reply", "Raja", "Mom"))
        assertTrue(Guards.IndexGuard.check(e, screen("Reply", "Mom", "Dad"), size) is IndexCheck.Gone)
    }

    @Test fun unlabelledIconFollowsItsRow() {
        val e = entry("", screen(null, "Raja", "Mom"))
        assertTrue(Guards.IndexGuard.check(e, screen(null, "Raja", "Mom"), size) is IndexCheck.Same)
        assertEquals(750, (Guards.IndexGuard.check(e, screen(null, "Mom", "Raja"), size) as IndexCheck.Moved).cy)
        assertTrue(Guards.IndexGuard.check(e, screen(null, "Dad", "Sis"), size) is IndexCheck.Gone)
    }
}
