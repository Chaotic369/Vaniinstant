package com.vani.app

import com.vani.app.executor.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

class CanvasDrawTest {
    private val white = 0xFFFFFF
    private val canvas = Bounds(20, 20, 580, 580)

    /** A paint app that draws with an offset and a scale, as a real one can. */
    private class Paint(
        val dx: Int = 0, val dy: Int = 0, val scale: Double = 1.0, val brush: Int = 0x000000,
        val undoWorks: Boolean = true, val hasButton: Boolean = true, val secure: Boolean = false,
    ) : CanvasPort {
        var px = IntArray(600 * 600) { 0xFFFFFF }
        private val history = ArrayList<IntArray>()
        var strokes = 0

        override suspend fun shot(): Shot = if (secure) Shot.Secure else Shot.Ok(Picture(600, 600, px.copyOf()))
        override suspend fun stroke(points: List<Pair<Int, Int>>): Boolean {
            strokes++
            history.add(px.copyOf())
            val moved = points.map { (x, y) -> (300 + (x - 300) * scale + dx) to (300 + (y - 300) * scale + dy) }
            for ((a, b) in moved.zipWithNext()) {
                val n = hypot(b.first - a.first, b.second - a.second).toInt() + 1
                for (i in 0..n) dot((a.first + (b.first - a.first) * i / n).roundToInt(), (a.second + (b.second - a.second) * i / n).roundToInt())
            }
            return true
        }
        private fun dot(x: Int, y: Int) {
            for (j in -3..3) for (i in -3..3) if (i * i + j * j <= 9 && x + i in 0 until 600 && y + j in 0 until 600) px[(y + j) * 600 + x + i] = brush
        }
        override suspend fun tap(x: Int, y: Int): Boolean {
            history.add(px.copyOf())
            val target = px[y * 600 + x]
            val queue = ArrayDeque(listOf(y * 600 + x))
            while (queue.isNotEmpty()) {
                val i = queue.removeFirst()
                if (i !in px.indices || px[i] != target || px[i] == brush) continue
                px[i] = brush
                queue.add(i - 1); queue.add(i + 1); queue.add(i - 600); queue.add(i + 600)
            }
            return true
        }
        override suspend fun hasUndo() = hasButton
        override suspend fun undo(): Boolean { if (undoWorks) px = history.removeAt(history.lastIndex); return true }
    }

    private fun circle(cx: Int, cy: Int, r: Int) = PlanShape((0..48).map {
        (cx + r * cos(it * Math.PI / 24)).roundToInt() to (cy + r * sin(it * Math.PI / 24)).roundToInt()
    })
    private val square = PlanShape(listOf(150 to 150, 400 to 150, 400 to 400, 150 to 400, 150 to 150))
    private fun draw(p: Paint, vararg s: PlanShape, blind: Boolean = false) = runBlocking { CanvasDraw(p, canvas).draw(s.toList(), blind) }

    @Test fun circleOnAnExactCanvasIsVerified() {
        val app = Paint()
        assertTrue(draw(app, circle(300, 300, 120)).startsWith("VERIFIED"))
        assertEquals(2, app.strokes)
    }

    @Test fun offsetAndScaleAreLearnedFromTheTestStroke() {
        val app = Paint(dx = 25, dy = -18, scale = 1.15)
        val result = draw(app, circle(300, 300, 120))
        assertTrue(result, result.startsWith("VERIFIED"))
        assertEquals("the test stroke was undone, one stroke for the circle", 2, app.strokes)
    }

    @Test fun aSceneIsDrawnInOrder() {
        val result = draw(Paint(), square, circle(275, 275, 90))
        assertTrue(result, result.startsWith("VERIFIED: shape 1") && result.contains("shape 2"))
    }

    @Test fun namedShapesAreDrawnAndVerified() {
        for (spec in listOf("circle:0.5,0.5,0.2", "rect:0.25,0.25,0.7,0.6", "triangle:0.5,0.25;0.75,0.7;0.25,0.7", "star:0.5,0.5,0.25")) {
            val result = runBlocking { CanvasDraw(Paint(), canvas).draw(Canvases.shapes(spec, null, 600 to 600), false) }
            assertTrue("$spec: $result", result.startsWith("VERIFIED"))
        }
    }

    @Test fun aWrongColourStopsBeforeDrawing() {
        val app = Paint(brush = 0x0000FF)
        val result = draw(app, square.copy(color = 0xFF0000))
        assertTrue(result, result.startsWith("FAILED") && result.contains("#0000FF"))
        assertTrue(app.px.all { it == white })
    }

    @Test fun theNextColourIsAskedFor() {
        val result = draw(Paint(), square.copy(color = 0x000000), circle(300, 300, 60).copy(color = 0xFF0000))
        assertTrue(result, result.startsWith("UNCONFIRMED") && result.contains("#FF0000") && result.contains("number 2"))
    }

    @Test fun aFailingUndoStopsAtOnce() {
        val app = Paint(undoWorks = false)
        assertTrue(draw(app, square).startsWith("UNCONFIRMED"))
        assertEquals(1, app.strokes)
    }

    @Test fun withoutUndoNothingExtraIsDrawnAndAMissIsReported() {
        val app = Paint(dx = 60, hasButton = false)
        val result = draw(app, square)
        assertTrue(result, result.startsWith("UNCONFIRMED") && result.contains("does not match"))
        assertEquals(1, app.strokes)
    }

    @Test fun blockedScreenshotsAreNeverCalledVerified() {
        assertTrue(draw(Paint(secure = true), square, blind = true).startsWith("UNCONFIRMED: drawn, not verified"))
        val app = Paint(secure = true)
        assertTrue(draw(app, square).startsWith("FAILED"))
        assertEquals(0, app.strokes)
    }

    @Test fun pointsOutsideTheCanvasAreRefused() {
        val app = Paint()
        assertTrue(draw(app, PlanShape(listOf(5 to 5, 300 to 300))).startsWith("FAILED"))
        assertEquals(0, app.strokes)
    }

    @Test fun aClosedShapeIsFilled() = runBlocking {
        val app = Paint()
        app.stroke(square.points)
        assertTrue(CanvasDraw(app, canvas).fill(275 to 275, 0x000000).startsWith("VERIFIED"))
    }

    @Test fun aShapeWithAGapIsNotFilled() = runBlocking {
        val app = Paint()
        app.stroke(listOf(150 to 150, 400 to 150, 400 to 400, 150 to 400, 150 to 200))
        val before = app.px.copyOf()
        assertTrue(CanvasDraw(app, canvas).fill(275 to 275, null).contains("gap"))
        assertTrue(before.contentEquals(app.px))
    }

    private class Node(
        override val bounds: Bounds, override val contentDesc: String? = null, override val clickable: Boolean = false,
        override val children: List<UiNode> = emptyList(),
    ) : UiNode {
        override val viewId: String? = null
        override val text: String? = null
        override val editable = false
        override val password = false
        override val scrollable = false
        override fun scroll(forward: Boolean) = false
        override fun click() = true
        override fun longClick() = true
        override fun setText(value: String) = false
    }

    @Test fun theCanvasIsFoundAndCutClearOfToolbars() {
        val surface = Node(Bounds(0, 100, 600, 900))
        val bar = Node(Bounds(0, 820, 600, 900), "Brush", clickable = true)
        val undo = Node(Bounds(500, 20, 580, 80), "Undo", clickable = true)
        val root = Node(Bounds(0, 0, 600, 1000), children = listOf(surface, bar, undo))
        val found = Canvases.find(root, 600 to 1000)!!
        assertEquals(Bounds(0, 100, 600, 900), found)
        assertEquals(Bounds(0, 100, 600, 820), Canvases.clearOf(found, root))
        assertEquals(undo, Canvases.undoButton(root))
        assertNull(Canvases.undoButton(surface))
    }

    @Test fun shapeTextIsParsed() {
        val shapes = Canvases.shapes("#FF0000:0.1,0.1;0.5,0.5|0.2,0.2;0.3,0.3", null, 1000 to 2000)
        assertEquals(0xFF0000, shapes[0].color)
        assertNull(shapes[1].color)
        assertEquals(500 to 1000, shapes[0].points[1])
    }
}
