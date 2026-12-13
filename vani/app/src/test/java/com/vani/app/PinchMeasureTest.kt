package com.vani.app

import com.vani.app.data.Step
import com.vani.app.data.StepType
import com.vani.app.executor.*
import com.vani.app.executor.PinchMeasure.Verdict
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln

/** F21: finger geometry, reading the scale back, the verdict, the corrected retry, and the whole step over a simulated zoomable page. */
class PinchMeasureTest {
    private val W = 1000; private val H = 2000
    @Before fun forgetUserZoom() { StepExecutor(FakeScreenBase()).forgetUserZoom() }

    // ------------------------------------------------------------ geometry
    @Test fun fingersAreOppositeAndEquallyFarFromTheCentre() {
        val f = PinchMeasure.fit(500, 1000, 50.0, 400.0, W, H)
        val (ax, ay) = f.startA(); val (bx, by) = f.startB(); val (ax1, ay1) = f.endA(); val (bx1, by1) = f.endB()
        assertEquals(500.0, ((ax + bx) / 2).toDouble(), 0.01); assertEquals(1000.0, ((ay + by) / 2).toDouble(), 0.01)
        assertEquals(500.0, ((ax1 + bx1) / 2).toDouble(), 0.01); assertEquals(1000.0, ((ay1 + by1) / 2).toDouble(), 0.01)
        assertEquals(hypot(ax - 500.0, ay - 1000.0), hypot(bx - 500.0, by - 1000.0), 0.01)
        assertEquals(0, f.shiftPx); assertFalse(f.shrunk)
    }

    @Test fun zoomOutKeepsItsDirection() {
        val f = PinchMeasure.fit(500, 1000, 400.0, 50.0, W, H)
        assertTrue(f.r0 > f.r1)
    }

    @Test fun nearAnEdgeBothFingersShrinkTogetherAndStayOnScreen() {
        val f = PinchMeasure.fit(200, 1000, 80.0, 300.0, W, H)   // target close to the left edge
        val m = PinchMeasure.margin(W, H)
        assertEquals("centre kept on the target", 200, f.cx)
        assertTrue(f.shrunk)
        for ((x, y) in listOf(f.startA(), f.endA(), f.startB(), f.endB())) { assertTrue(x >= m - 1 && x <= W - m + 1); assertTrue(y >= m - 1 && y <= H - m + 1) }
        val (ax, ay) = f.endA(); val (bx, by) = f.endB()
        assertEquals(hypot(ax - f.cx.toDouble(), ay - f.cy.toDouble()), hypot(bx - f.cx.toDouble(), by - f.cy.toDouble()), 0.01)
        assertEquals("ratio kept", 300.0 / 80.0, f.r1.toDouble() / f.r0, 0.2)
    }

    @Test fun whenShrinkingWouldMakeTheFingersTooCloseTheCentreMovesInstead() {
        val f = PinchMeasure.fit(120, 1000, 60.0, 400.0, W, H)
        assertTrue(f.shiftPx > 0 && !f.shrunk); assertEquals(400.0, f.r1.toDouble(), 1.0)
    }

    @Test fun inTheCornerTheCentreMovesInsteadOfLosingTheGesture() {
        val f = PinchMeasure.fit(10, 10, 60.0, 300.0, W, H)
        assertTrue(f.shiftPx > 0)
        val m = PinchMeasure.margin(W, H)
        for ((x, y) in listOf(f.startA(), f.endA(), f.startB(), f.endB())) { assertTrue(x >= m - 1); assertTrue(y >= m - 1) }
        assertTrue(f.r1 >= 290)
    }

    @Test fun tooSmallRadiusIsRaisedAndTooBigOneIsCut() {
        val small = PinchMeasure.fit(500, 1000, 5.0, 100.0, W, H)
        assertTrue(small.r0 >= PinchMeasure.minRadius(W, H).toInt())
        val big = PinchMeasure.fit(500, 1000, 100.0, 5000.0, W, H)
        assertTrue(big.r1 * PinchMeasure.DIAG <= W / 2 - PinchMeasure.margin(W, H) + 1)
        assertTrue(big.ratioLimited || big.r1.toDouble() / big.r0 < 50)
    }

    // ------------------------------------------------------------ reading the scale
    private fun items(scale: Double, fx: Double = 500.0, fy: Double = 1000.0, n: Int = 6): List<PinchMeasure.Item> = (0 until n).map { i ->
        val x = 150.0 + 200 * (i % 3); val y = 700.0 + 250 * (i / 3)
        PinchMeasure.Item("k$i", fx + scale * (x - fx), fy + scale * (y - fy), 120.0 * scale, 60.0 * scale)
    }

    @Test fun sizeAndDistanceAgree() {
        val r = PinchMeasure.measure(items(1.0), items(1.5))!!
        assertEquals(1.5, r.scale, 0.01)
        assertTrue(r.sizes > 0 && r.distances > 0)
    }

    @Test fun whenSizesCannotBeUsedDistancesStillTellTheScale() {
        val pos = { l: List<PinchMeasure.Item> -> l.map { it.copy(w = 0.0, h = 0.0) } }
        val r = PinchMeasure.measure(pos(items(1.0)), pos(items(2.0)))!!
        assertEquals(2.0, r.scale, 0.01); assertEquals(0, r.sizes)
    }

    @Test fun reflowedTextIsNotUsedForSize() {
        val before = items(1.0); val after = items(1.5).map { it.copy(w = it.w * 0.5) }   // width halves, height grows: re-flow
        val r = PinchMeasure.measure(before, after)!!
        assertEquals(0, r.sizes); assertEquals(1.5, r.scale, 0.01)
    }

    @Test fun disagreeingReadingsAndTooFewReadingsGiveNothing() {
        val before = items(1.0, n = 4)
        val mixed = items(1.5, n = 4).mapIndexed { i, it -> if (i % 2 == 0) it.copy(w = it.w * 2, h = it.h * 2) else it.copy(w = it.w * 0.5, h = it.h * 0.5) }
        assertNull(PinchMeasure.measure(before, mixed.map { it.copy(cx = 500.0, cy = 1000.0) }))
        assertNull("one element seen in both looks", PinchMeasure.measure(items(1.0, n = 1), items(2.0, n = 1)))
        assertNull(PinchMeasure.measure(items(1.0), emptyList()))
    }

    private class N(val label: String, override val bounds: Bounds, override val scrollable: Boolean = false, val kids: List<UiNode> = emptyList(), override val viewId: String? = null, override val text: String? = label) : UiNode {
        override val contentDesc: String? = null; override val editable = false; override val password = false
        override val children: List<UiNode> get() = kids
        override fun click() = false; override fun longClick() = false; override fun setText(value: String) = false; override fun scroll(forward: Boolean) = false
    }

    @Test fun onlyTrustworthyElementsBecomeAnchors() {
        val root = N("", Bounds(0, 0, W, H), kids = listOf(
            N("Good", Bounds(100, 500, 300, 560)),
            N("12:45", Bounds(100, 600, 300, 660)),                       // ticking
            N("Twin", Bounds(100, 700, 300, 760)), N("Twin", Bounds(100, 800, 300, 860)),   // duplicate label
            N("Tiny", Bounds(100, 900, 110, 910)),
            N("Huge", Bounds(0, 0, W, H / 2 + 100)),                      // viewport sized
            N("Edge", Bounds(900, 1000, 1100, 1060)),                     // partly off screen
            N("Viewport", Bounds(0, 100, W, 400), scrollable = true),
        ))
        val keys = PinchMeasure.treeItems(root, W, H, 500, 1000).map { it.key.substringAfter('|').substringBefore('|') }
        assertEquals(listOf("Good"), keys)
    }

    @Test fun ocrLinesNeedLettersAndAreUnique() {
        val lines = listOf(OcrLine("Station Road", 300, 900), OcrLine("12:45", 900, 20), OcrLine("ok", 400, 500), OcrLine("Park", 100, 1200), OcrLine("Park", 700, 1300), OcrLine("Museum", 600, 800))
        val got = PinchMeasure.ocrItems(lines, W, H, 500, 1000).map { it.key }
        assertEquals(setOf("station road", "museum"), got.toSet())
    }

    // ------------------------------------------------------------ verdict and correction
    @Test fun verdictsFollowTheMeasuredScale() {
        val inAny = PinchMeasure.Spec.of(true, null, null); val in2 = PinchMeasure.Spec.of(true, 2f, null); val out2 = PinchMeasure.Spec.of(false, 2f, null)
        assertEquals(Verdict.UNMEASURED, PinchMeasure.judge(inAny, null))
        assertEquals(Verdict.NO_EFFECT, PinchMeasure.judge(inAny, 1.02))
        assertEquals(Verdict.WRONG_WAY, PinchMeasure.judge(inAny, 0.6))
        assertEquals(Verdict.SHORT, PinchMeasure.judge(inAny, 1.08))
        assertEquals(Verdict.REACHED, PinchMeasure.judge(inAny, 1.4))
        assertEquals(Verdict.REACHED, PinchMeasure.judge(in2, 1.9))
        assertEquals(Verdict.SHORT, PinchMeasure.judge(in2, 1.4))
        assertEquals(Verdict.OVERSHOT, PinchMeasure.judge(in2, 3.0))
        assertEquals("zoom out asked as 2 means half size", 0.5, out2.target!!, 1e-9)
        assertEquals(Verdict.REACHED, PinchMeasure.judge(out2, 0.52))
        assertEquals(Verdict.WRONG_WAY, PinchMeasure.judge(out2, 1.5))
    }

    @Test fun correctionUsesTheGainOfTheFirstTry() {
        val spec = PinchMeasure.Spec.of(true, 2f, null)
        val first = PinchMeasure.first(spec, W, H)
        assertEquals("fingers move by the asked ratio", 2.0, first.r1 / first.r0, 1e-6)
        // the app only delivered half of the effect (gain 0.5): ln(1.414) / ln(2)
        val c = PinchMeasure.correction(spec, first, 1.4142, 1.4142)!!
        assertTrue(c.zoomIn)
        val wantRemaining = ln(2.0) - ln(1.4142)
        assertEquals("ratio = remaining / gain", wantRemaining / 0.5, ln(c.r1 / c.r0), 0.02)
    }

    @Test fun correctionAfterNothingHappenedStartsWiderAndNothingIsRetriedWhenCloseEnough() {
        val spec = PinchMeasure.Spec.of(true, 2f, null)
        val first = PinchMeasure.first(spec, W, H)
        val c = PinchMeasure.correction(spec, first, 1.0, 1.0)!!
        assertEquals(first.far * 1.5, c.far, 1.0)
        assertNull(PinchMeasure.correction(spec, first, 1.95, 1.95))
    }

    @Test fun overshootIsCorrectedByPinchingBack() {
        val spec = PinchMeasure.Spec.of(true, 2f, null)
        val c = PinchMeasure.correction(spec, PinchMeasure.first(spec, W, H), 3.0, 3.0)!!
        assertFalse(c.zoomIn)
    }

    // ------------------------------------------------------------ the whole step over a simulated page
    /** Labelled boxes that zoom about the pinch centre. [gain]: how much of the finger ratio the app turns into zoom. [maxZoom]: the app's limit. */
    private class ZoomPage(val gain: Double = 1.0, val maxZoom: Double = 4.0, val minZoom: Double = 1.0, val labelled: Boolean = true, var scale: Double = 1.0) : ScreenDriver {
        var tx = 0.0; var ty = 0.0
        val gestures = mutableListOf<IntArray>()
        override suspend fun root(): UiNode? {
            val kids = (0 until 12).map { i ->
                val x = 100.0 + 300 * (i % 3); val y = 500.0 + 260 * (i / 3)
                val l = scale * x + tx; val t = scale * y + ty
                FakeNode(text = if (labelled) "Item $i" else null, bounds = Bounds(l.toInt(), t.toInt(), (l + 200 * scale).toInt(), (t + 80 * scale).toInt()))
            }
            return FakeNode(bounds = Bounds(0, 0, 1000, 2000), children = kids)
        }
        override suspend fun currentPackage() = "com.test"
        override suspend fun screenSize() = 1000 to 2000
        override suspend fun tapAt(x: Int, y: Int) = false
        override suspend fun longPressAt(x: Int, y: Int) = false
        override suspend fun swipe(direction: String, gentle: Boolean) = false
        override suspend fun back() = false
        override suspend fun launch(packageName: String) = true
        override suspend fun pause(ms: Long) {}
        override suspend fun pinchRadii(cx: Int, cy: Int, r0: Int, r1: Int, durationMs: Long): Boolean {
            gestures += intArrayOf(cx, cy, r0, r1)
            val want = scale * Math.pow(r1.toDouble() / r0, gain)
            val ns = want.coerceIn(minZoom, maxZoom); val k = ns / scale
            tx = cx + k * (tx - cx); ty = cy + k * (ty - cy); scale = ns
            return true
        }
    }
    private fun pinch(value: String, scale: Float? = null, amount: Float? = null) = Step(StepType.PINCH, value = value, scale = scale, amount = amount, timeoutMs = 3000, retries = 0)

    @Test fun anIdealAppReachesTheAskedScaleInOneGesture() = runTest {
        val p = ZoomPage(); val msg = StepExecutor(p).runStep(pinch("in", 2f))
        assertEquals(1, p.gestures.size); assertEquals(2.0, p.scale, 1e-6)
        assertTrue(msg, msg.startsWith("Zoomed in x2")); assertFalse(msg.contains("NOT confirmed"))
        assertFalse(msg.contains("corrected"))
    }

    @Test fun anAppThatDeliversHalfTheEffectIsCorrectedOnce() = runTest {
        val p = ZoomPage(gain = 0.5, maxZoom = 8.0); val msg = StepExecutor(p).runStep(pinch("in", 2f))
        assertEquals(2, p.gestures.size)
        assertEquals("final zoom within the tolerance of x2", 2.0, p.scale, 2.0 * 0.17)
        assertTrue(msg, msg.contains("corrected once")); assertFalse(msg.contains("NOT confirmed"))
    }

    @Test fun zoomOutIsMeasuredToo() = runTest {
        val p = ZoomPage(minZoom = 0.2, scale = 2.0); val msg = StepExecutor(p).runStep(pinch("out", 2f))
        assertEquals(1.0, p.scale, 0.15); assertTrue(msg, msg.startsWith("Zoomed out"))
    }

    @Test fun anAppAtItsLimitFailsHonestlyAfterAtMostTwoGestures() = runTest {
        val p = ZoomPage(maxZoom = 1.0)
        val e = try { StepExecutor(p).runStep(pinch("in", 2f)); null } catch (e: StepFailure) { e }
        assertNotNull(e); assertTrue(e!!.acted); assertTrue(e.message, e.message!!.contains("no effect") && e.message!!.contains("zoom limit"))
        assertEquals(2, p.gestures.size)
    }

    @Test fun inLiveModeNoEffectIsANoteThatForbidsClaimingSuccess() = runTest {
        val p = ZoomPage(maxZoom = 1.0); val msg = StepExecutor(p, failOnNoEffect = false).runStep(pinch("in"))
        assertTrue(msg, msg.contains("NOT confirmed"))
    }

    @Test fun withoutAScaleTheOldDefaultGestureIsUsedAndTheZoomIsReported() = runTest {
        val p = ZoomPage(); val msg = StepExecutor(p).runStep(pinch("in"))
        assertEquals(1, p.gestures.size); assertTrue(p.scale >= 1.15); assertTrue(msg, msg.startsWith("Zoomed in x"))
        val g = p.gestures[0]; assertEquals("span 45% of the shorter side", 225.0, g[3].toDouble(), 2.0)
    }

    @Test fun aPinchNearTheEdgeKeepsBothFingersOnScreen() = runTest {
        val p = ZoomPage(); StepExecutor(p).runStep(Step(StepType.PINCH, com.vani.app.data.Target(text = "Item 0"), value = "in", scale = 1.5f, retries = 0))
        val m = PinchMeasure.margin(1000, 2000)
        for (g in p.gestures) { val f = PinchMeasure.fit(g[0], g[1], g[2].toDouble(), g[3].toDouble(), 1000, 2000); assertEquals(0, f.shiftPx); assertTrue(g[0] - g[3] * PinchMeasure.DIAG >= m - 2) }
    }

    @Test fun noLabelledElementsMeansNoClaimAboutTheAmount() = runTest {
        val p = ZoomPage(labelled = false); val msg = StepExecutor(p).runStep(pinch("in", 2f))
        assertTrue(msg, msg.contains("could not be measured") && msg.contains("NOT confirmed"))
        assertEquals("no retry without a measurement", 1, p.gestures.size)
    }

    @Test fun aRejectedGestureFailsAtOnce() = runTest {
        val p = object : ZoomPageBase() { override suspend fun pinchRadii(cx: Int, cy: Int, r0: Int, r1: Int, durationMs: Long) = false }
        val e = try { StepExecutor(p).runStep(pinch("in")); null } catch (e: StepFailure) { e }
        assertTrue(e?.message, e!!.message!!.contains("rejected"))
    }

    private open class ZoomPageBase : FakeScreenBase()
}
