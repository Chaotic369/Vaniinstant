package com.vani.app

import com.vani.app.data.*
import com.vani.app.data.Target
import com.vani.app.executor.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** F15: a replay skips what the screen proves is already done, and never types a PIN or flips a switch again. */
class AlreadyDoneTest {
    private class Box(
        override val text: String? = null, override val bounds: Bounds = Bounds(0, 0, 1000, 2000), override val viewId: String? = null,
        override val checked: Boolean? = null, override val editable: Boolean = false, override val password: Boolean = false,
        override val focused: Boolean = false, override val clickable: Boolean = false, override val children: List<UiNode> = emptyList(),
    ) : UiNode {
        override val contentDesc: String? = null
        override val scrollable = false
        var typed: String? = null
        override fun click() = false
        override fun longClick() = false
        override fun setText(value: String): Boolean { typed = value; return true }
        override fun scroll(forward: Boolean) = false
    }

    private class Phone(var pkg: String = "com.app", var screen: () -> List<UiNode>) : ScreenDriver {
        var taps = 0; var opened = 0; var launched = 0; var clock = 0L
        var onTap: () -> Unit = {}
        override suspend fun root(): UiNode = Box(children = screen())
        override suspend fun currentPackage() = pkg
        override suspend fun screenSize() = 1000 to 2000
        override suspend fun tapAt(x: Int, y: Int): Boolean { taps++; onTap(); return true }
        override suspend fun longPressAt(x: Int, y: Int) = false
        override suspend fun swipe(direction: String, gentle: Boolean) = false
        override suspend fun back() = false
        override suspend fun launch(packageName: String): Boolean { launched++; pkg = packageName; return true }
        override suspend fun openUrl(url: String, packageName: String?): Boolean { opened++; return true }
        override suspend fun pause(ms: Long) { clock += ms }
    }

    private fun row(label: String, on: Boolean, top: Int = 200) = Box(bounds = Bounds(0, top, 1000, top + 100), children = listOf(
        Box(label, Bounds(50, top, 500, top + 100)), Box(bounds = Bounds(800, top, 950, top + 100), checked = on, clickable = true)))
    private fun button(label: String, top: Int = 200) = Box(label, Bounds(100, top, 600, top + 100), clickable = true)

    private suspend fun run(p: Phone, vararg steps: Step, secret: String = "1234", notes: MutableList<String> = mutableListOf()): String? =
        StepExecutor(p, strict = true, softExpect = true, secretProvider = { secret }, clock = { p.clock })
            .run(steps.toList(), emptyMap()) { if (it is StepEvent.Done) notes += it.note }

    private val wifiOn = Step(StepType.TAP, Target(text = "Wi-Fi"), retries = 0, toggleOn = true, expect = "Connected", pkgAfter = "com.other")

    @Test fun appInFrontIsNotLaunchedAgain() = runTest {
        val p = Phone { listOf(button("Home")) }; val notes = mutableListOf<String>()
        assertNull(run(p, Step(StepType.LAUNCH, value = "com.app"), notes = notes))
        assertEquals(0, p.launched); assertTrue(notes[0].startsWith(AlreadyDone.PREFIX))
    }

    @Test fun switchAlreadyOnIsNotTappedAndItsLearnedResultIsNotWaitedFor() = runTest {
        val p = Phone { listOf(row("Wi-Fi", true)) }; val notes = mutableListOf<String>()
        assertNull(run(p, wifiOn, notes = notes))
        assertEquals(0, p.taps); assertTrue(notes[0], notes[0].contains("already ON"))
    }

    @Test fun switchThatIsOffIsTappedAndMustEndOn() = runTest {
        var on = false
        val p = Phone { listOf(row("Wi-Fi", on)) }; p.onTap = { on = true }
        assertNull(run(p, wifiOn.copy(expect = null, pkgAfter = null)))
        assertEquals(1, p.taps)
        val stuck = Phone { listOf(row("Wi-Fi", false)) }
        assertNotNull(run(stuck, wifiOn.copy(expect = null, pkgAfter = null)))
    }

    @Test fun unreadableSwitchIsNotTapped() = runTest {
        val p = Phone { listOf(row("Wi-Fi", true), row("Wi-Fi", false, 600)) }
        assertTrue(run(p, wifiOn)!!.contains("could not be read")); assertEquals(0, p.taps)
    }

    @Test fun lockedEditorIsNotToggledBackByALockStep() = runTest {
        val p = Phone { listOf(button("Unlock editor")) }; val notes = mutableListOf<String>()
        assertNull(run(p, Step(StepType.TAP, Target(text = "Lock editor"), retries = 0), notes = notes))
        assertEquals(0, p.taps); assertTrue(notes[0], notes[0].contains("already locked"))
    }

    @Test fun exactPageIsNotReloadedButABareSiteIs() = runTest {
        fun phone(shown: String) = Phone("com.android.chrome") { listOf(Box(shown, Bounds(0, 0, 1000, 100), viewId = "com.android.chrome:id/url_bar", editable = true)) }
        val same = phone("github.com/me/repo")
        assertNull(run(same, Step(StepType.OPEN_URL, value = "https://www.github.com/me/repo/", retries = 0)))
        assertEquals(0, same.opened)
        assertFalse(AlreadyDone.urlOpen(phone("github.com").root(), "https://github.com"))
        assertFalse(AlreadyDone.urlOpen(phone("github.com/me/other").root(), "https://github.com/me/repo"))
        assertFalse(AlreadyDone.urlOpen(phone("github.com").root(), "https://github.com/me/repo"))
    }

    private val pin = Step(StepType.ENTER_PIN, mode = "nosubmit", retries = 0, timeoutMs = 1000)

    @Test fun pinIsNotTypedOnceTheNextScreenIsThere() = runTest {
        val search = Box(bounds = Bounds(0, 0, 900, 100), editable = true, focused = true)
        var opened = false
        val p = Phone { listOf(search, button("Balance"), button(if (opened) "Statement" else "Home", 600)) }; val notes = mutableListOf<String>()
        p.onTap = { opened = true }
        assertNull(run(p, pin, Step(StepType.TAP, Target(text = "Balance"), retries = 0), notes = notes))
        assertTrue(notes[0], notes[0].startsWith(AlreadyDone.PREFIX)); assertNull(search.typed)
    }

    @Test fun aKeypadWaitingForOkIsNotTakenAsDone() {
        val keys = (0..9).map { button("$it", 100 * it) }
        val screen = Box(children = keys + button("OK", 1500))
        assertTrue(AlreadyDone.keypadWithOk(screen, Target(text = "OK")))
        assertFalse(AlreadyDone.keypadWithOk(screen, Target(text = "Balance")))
        assertFalse(AlreadyDone.keypadWithOk(Box(children = listOf(button("OK"))), Target(text = "OK")))
    }

    @Test fun pinIsNeverTypedIntoAnUnrelatedField() = runTest {
        val search = Box(bounds = Bounds(0, 0, 900, 100), editable = true, focused = true)
        val p = Phone { listOf(search) }
        assertNotNull(run(p, pin)); assertNull(search.typed)
    }

    @Test fun aPinScreenStillGetsThePin() = runTest {
        val field = Box(bounds = Bounds(0, 300, 900, 400), editable = true, password = true, focused = true)
        val p = Phone { listOf(field, button("Balance", 900)) }
        run(p, pin, Step(StepType.TAP, Target(text = "Balance"), retries = 0))
        assertEquals("1234", field.typed)
    }
}
