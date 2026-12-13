package com.vani.app

import com.vani.app.data.Step
import com.vani.app.data.StepType
import com.vani.app.data.Target
import com.vani.app.executor.StepExecutor
import com.vani.app.executor.StepFailure
import com.vani.app.executor.UiNode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A locked code editor: the only editable node Chrome exposes is its own address bar. */
class AddressBarGuardTest {
    private class Browser(focused: Boolean) : FakeScreenBase() {
        var typed: String? = null
        private val bar: UiNode = object : UiNode by FakeNode(viewId = "com.android.chrome:id/url_bar", editable = true) {
            override val focused = focused
            override val text: String? get() = typed
            override fun setText(value: String): Boolean { typed = value; return true }
        }
        override suspend fun root(): UiNode = FakeNode(children = listOf(bar))
    }

    private fun type(d: Browser, target: Target?, strict: Boolean): String = runBlocking {
        try {
            StepExecutor(d, strict = strict).runStep(Step(StepType.SET_TEXT, target, value = "code", timeoutMs = 300, retries = 0)); ""
        } catch (e: StepFailure) { e.message ?: "" }
    }

    @Test fun missingFieldNeverFallsBackToAddressBar() {
        for (strict in listOf(true, false)) for (focused in listOf(true, false)) {
            val d = Browser(focused)
            val msg = type(d, Target(text = "Code editor"), strict)
            assertNull(d.typed)
            assertTrue(msg, msg.isNotEmpty())
        }
    }

    @Test fun unnamedTypingIsRefused() {
        val d = Browser(true)
        assertTrue(type(d, null, true).contains("address bar"))
        assertNull(d.typed)
    }

    @Test fun namedAddressBarStillWorks() {
        val d = Browser(true)
        assertEquals("", type(d, Target(viewId = "com.android.chrome:id/url_bar"), true))
        assertEquals("code", d.typed)
    }
}
