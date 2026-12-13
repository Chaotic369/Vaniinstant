package com.vani.app

import com.vani.app.executor.ShapePaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class ShapePathsTest {
    private val screen = 1000 to 2000
    private fun parse(s: String) = ShapePaths.parse(s, screen)

    @Test fun aCircleIsRoundAndOverlapsItsStart() {
        val p = parse("circle:0.5,0.5,0.2")
        assertTrue(p.size in 65..135)
        assertTrue(p.all { kotlin.math.abs(hypot(it.first - 500.0, it.second - 1000.0) - 200) < 1.5 })
        assertTrue(p.last() != p.first())
        val runs = ShapePaths.runs(p)
        assertEquals("constant speed all the way round", 1, runs.size)
    }

    @Test fun aRectangleKeepsItsCornersAndSlowsThere() {
        val p = parse("rect:0.1,0.1,0.5,0.3")
        assertEquals(listOf(100 to 200, 500 to 200, 500 to 600, 100 to 600, 100 to 200), p.take(5))
        assertEquals("2.5% of 1600 px past the start", 140 to 200, p.last())
        val runs = ShapePaths.runs(p)
        val speeds = runs.map { r -> r.points.zipWithNext().sumOf { (a, b) -> hypot((b.first - a.first).toDouble(), (b.second - a.second).toDouble()) } / r.ms }
        assertTrue(speeds.any { it < 0.4 } && speeds.any { it > 0.9 })
    }

    @Test fun thePartsOfAStrokeJoinUp() {
        val runs = ShapePaths.runs(parse("star:0.5,0.5,0.3"))
        assertTrue(runs.zipWithNext().all { (a, b) -> a.points.last() == b.points.first() })
    }

    @Test fun eachShapeHasItsPoints() {
        assertEquals(2, parse("line:0.1,0.1;0.2,0.2").size)
        assertEquals(3, parse("0.1,0.1;0.2,0.2;0.3,0.1").size)
        assertTrue(parse("triangle:0.1,0.1;0.5,0.1;0.3,0.3").size >= 5)
        assertTrue(parse("star:0.5,0.5,0.3").size >= 12)
    }

    @Test fun badShapesAreRefused() {
        for (bad in listOf("circle:0.5,0.5", "circle:0.9,0.5,0.3", "rect:0.5,0.1,0.1,0.3", "blob:0.1,0.1", "line:0.1,0.1")) {
            assertTrue(bad, runCatching { parse(bad) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
