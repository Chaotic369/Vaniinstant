package com.vani.app

import com.vani.app.data.*
import com.vani.app.data.Target
import com.vani.app.executor.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** F14: what a replay accepts as proof that a step did what it did when it was learned. */
class ReplayProofTest {
    private val before = "00".repeat(256)
    private val learned = "ff".repeat(256)

    private class Page(val after: String?) : ScreenDriver {
        var tapped = false
        var clock = 0L
        override suspend fun root(): UiNode = FakeNode(children = listOf(
            FakeNode(text = if (tapped) "Opened page" else "Menu", bounds = Bounds(100, 100, 300, 200)),
            FakeNode(text = "Footer", bounds = Bounds(100, 1800, 300, 1900)),
        ), bounds = Bounds(0, 0, 1000, 2000))
        override suspend fun currentPackage() = "com.android.chrome"
        override suspend fun screenSize() = 1000 to 2000
        override suspend fun tapAt(x: Int, y: Int): Boolean { tapped = true; return true }
        override suspend fun longPressAt(x: Int, y: Int) = false
        override suspend fun swipe(direction: String, gentle: Boolean) = false
        override suspend fun back() = false
        override suspend fun launch(packageName: String) = true
        override suspend fun pause(ms: Long) { clock += ms }
        override suspend fun regionThumb(x: Int, y: Int) = if (tapped) after else "00".repeat(256)
    }

    private suspend fun replay(page: Page, step: Step, proof: Boolean) =
        StepExecutor(page, strict = true, softExpect = true, requireProof = proof, clock = { page.clock }).run(listOf(step), emptyMap())

    private val tap = Step(StepType.TAP, Target(text = "Menu"), retries = 0)

    @Test fun matchingPicturePasses() = runTest {
        assertNull(replay(Page(learned), tap.copy(thumb = learned), proof = true))
    }
    @Test fun differentPictureFailsTheTest() = runTest {
        val err = replay(Page(before), tap.copy(thumb = learned), proof = true)
        assertTrue(err, err!!.contains("does not look the way"))
    }
    @Test fun testDoesNotPassWithoutAScreenshotButANormalRunDoes() = runTest {
        assertNotNull(replay(Page(null), tap.copy(thumb = learned), proof = true))
        assertNull(replay(Page(null), tap.copy(thumb = learned), proof = false))
    }
    @Test fun missingExpectedTextOnTheLastStepOnlyPassesANormalRun() = runTest {
        val step = tap.copy(expect = "Something else")
        assertNull(replay(Page(learned), step, proof = false))
        assertNotNull(replay(Page(learned), step, proof = true))
    }
}
