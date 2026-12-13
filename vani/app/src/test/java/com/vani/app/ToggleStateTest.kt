package com.vani.app

import com.vani.app.data.Target
import com.vani.app.executor.*
import org.junit.Assert.*
import org.junit.Test

/** A node that can be checkable and clickable, with a mutable state, so a tap can be simulated. */
class SwNode(
    override val text: String? = null, override val contentDesc: String? = null,
    override val bounds: Bounds = Bounds(0, 0, 100, 100), override val children: List<UiNode> = emptyList(),
    override val clickable: Boolean = false, var state: Boolean? = null,
) : UiNode {
    override val viewId: String? = null
    override val editable = false
    override val password = false
    override val scrollable = false
    override val checked: Boolean? get() = state
    override fun click() = false
    override fun longClick() = false
    override fun setText(value: String) = false
    override fun scroll(forward: Boolean) = false
}

class ToggleStateTest {
    private val size = 1000 to 2000
    private fun row(label: String, on: Boolean, y: Int): SwNode =
        SwNode(bounds = Bounds(0, y, 1000, y + 100), clickable = true, children = listOf(
            SwNode(text = label, bounds = Bounds(0, y, 700, y + 100)),
            SwNode(bounds = Bounds(800, y, 1000, y + 100), state = on)))
    private fun tgt(label: String) = Target(text = label, contentDesc = label)

    // ---- checkable controls ----
    @Test fun readsTheSwitchInTheRowOfTheLabel() {
        val root = SwNode(children = listOf(row("Wi-Fi", true, 100), row("Bluetooth", false, 300)))
        assertEquals(true, ToggleState.read(root, tgt("Wi-Fi"), "", size)?.on)
        assertEquals(false, ToggleState.read(root, tgt("Bluetooth"), "Bluetooth", size)?.on)
    }
    @Test fun readsASwitchThatCarriesTheLabelItself() {
        val root = SwNode(children = listOf(SwNode(contentDesc = "Lock editor", bounds = Bounds(0, 0, 200, 100), state = true)))
        assertEquals(true, ToggleState.read(root, tgt("Lock editor"), "", size)?.on)
    }
    @Test fun twoDifferentSwitchesWithTheSameLabelAreNotGuessed() {
        val root = SwNode(children = listOf(row("Notifications", true, 100), row("Notifications", false, 300)))
        assertNull(ToggleState.read(root, tgt("Notifications"), "", size))
    }
    @Test fun aLabelThatIsNotASwitchReadsNothing() {
        val root = SwNode(children = listOf(SwNode(text = "Settings", clickable = true), row("Wi-Fi", true, 300)))
        assertNull(ToggleState.read(root, tgt("Settings"), "", size))
    }
    @Test fun anUnlabelledSwitchIsReadByThePointThatWasTapped() {
        val root = SwNode(children = listOf(SwNode(bounds = Bounds(800, 100, 1000, 200), state = false)))
        val r = ToggleState.read(root, Target(relX = 0.9f, relY = 150f / 2000f), "", size)
        assertEquals(false, r?.on)
    }
    @Test fun offscreenSwitchIsIgnored() {
        val root = SwNode(children = listOf(row("Wi-Fi", true, 5000)))
        assertNull(ToggleState.read(root, tgt("Wi-Fi"), "", size))
    }

    // ---- what was asked ----
    @Test fun wantedStateIsReadPerControl() {
        assertEquals(false, ToggleState.wanted("turn off wifi", "Wi-Fi"))
        assertEquals(true, ToggleState.wanted("Turn on Wi-Fi", "Wi-Fi"))
        val s = "turn on wifi, turn off bluetooth"
        assertEquals(true, ToggleState.wanted(s, "Wi-Fi"))
        assertEquals(false, ToggleState.wanted(s, "Bluetooth"))
        assertEquals(true, ToggleState.wanted("enable dark mode", "Dark mode"))
        assertEquals(false, ToggleState.wanted("switch the wifi off", "Wi-Fi"))
        assertEquals(false, ToggleState.wanted("turn off wifi on my phone", "Wi-Fi"))
        assertEquals(true, ToggleState.wanted("wifi on karo", "Wi-Fi"))
        assertEquals(false, ToggleState.wanted("bluetooth band karo", "Bluetooth"))
    }
    @Test fun lockWordsMeanTheirState() {
        assertEquals(false, ToggleState.wanted("unlock the editor", "Lock editor"))
        assertEquals(true, ToggleState.wanted("lock the editor", "Lock editor"))
        assertEquals(false, ToggleState.wanted("unmute", "Mute"))
    }
    @Test fun unclearWordsAreNotGuessed() {
        assertNull(ToggleState.wanted("tap the wifi", "Wi-Fi"))
        assertNull(ToggleState.wanted("turn off the music", "Wi-Fi"))     // names another control
        assertNull(ToggleState.wanted("turn on wifi and turn off wifi", "Wi-Fi"))
        assertNull(ToggleState.wanted("", "Wi-Fi"))
        assertNull(ToggleState.wanted("turn on wifi", ""))
    }

    // ---- before and after ----
    @Test fun alreadyAsAskedMeansNoTap() {
        val on = ToggleState.Reading("\"Wi-Fi\"", true)
        assertTrue(ToggleState.skipNote(on, true)!!.startsWith("VERIFIED"))
        assertTrue(ToggleState.skipNote(on, true)!!.contains("Nothing was tapped"))
        assertNull(ToggleState.skipNote(on, false))
        assertNull(ToggleState.skipNote(on, null))
    }
    @Test fun afterTheTapTheRealStateIsReported() {
        val off = ToggleState.Reading("\"Wi-Fi\"", false)
        assertEquals("\"Wi-Fi\" was OFF, now ON (read from the screen)", ToggleState.afterNote(off, ToggleState.Reading("\"Wi-Fi\"", true), true))
        assertTrue(ToggleState.afterNote(off, ToggleState.Reading("\"Wi-Fi\"", false), true).startsWith("UNCONFIRMED"))
        assertTrue(ToggleState.afterNote(off, null, null).startsWith("UNCONFIRMED"))
        assertTrue(ToggleState.afterNote(ToggleState.Reading("x", true), ToggleState.Reading("x", false), true).startsWith("UNCONFIRMED"))
    }
    @Test fun joinPutsAnUnconfirmedStateFirst() {
        assertTrue(ToggleState.join("Tap on \"Wi-Fi\" via text", "UNCONFIRMED: still OFF").startsWith("UNCONFIRMED"))
        assertEquals("Tap; ok", ToggleState.join("Tap", "ok"))
        assertTrue(ToggleState.join("FAILED: x", "UNCONFIRMED: y").startsWith("FAILED"))
    }

    // ---- lock / unlock buttons that name their action ----
    private fun screen(vararg labels: String) = SwNode(children = labels.mapIndexed { i, l -> SwNode(text = l, clickable = true, bounds = Bounds(0, i * 120, 400, i * 120 + 100)) })

    @Test fun unlockOnAnAlreadyUnlockedEditorTapsNothing() {
        val ws = ToggleState.wordState(screen("Lock editor", "Copy"), "Unlock editor", size)!!
        val note = ToggleState.skipNote(ws)!!
        assertTrue(note, note.startsWith("ALREADY")); assertTrue(note.contains("already unlocked"))
    }
    @Test fun lockOnAnAlreadyLockedEditorTapsNothing() {
        val ws = ToggleState.wordState(screen("Unlock editor"), "Lock editor", size)!!
        assertTrue(ToggleState.skipNote(ws)!!.contains("already locked"))
    }
    @Test fun whenTheAskedButtonIsThereItIsTapped() {
        assertNull(ToggleState.skipNote(ToggleState.wordState(screen("Unlock editor"), "Unlock editor", size)!!))
        assertNull(ToggleState.skipNote(ToggleState.wordState(screen("Lock editor"), "Lock editor", size)!!))
    }
    @Test fun aBareWordIsOnlyAHintNotAProof() {
        val note = ToggleState.skipNote(ToggleState.wordState(screen("Lock screen"), "Unlock", size)!!)!!
        assertTrue(note, note.startsWith("UNCONFIRMED"))
    }
    @Test fun differentThingsAreNotTreatedAsOpposites() {
        // "Hide details" is not the opposite of "Show more"
        val ws = ToggleState.wordState(screen("Hide details"), "Show more", size)!!
        assertNull(ToggleState.skipNote(ws))
        assertNull(ToggleState.wordState(screen("Lock editor"), "Settings", size))
        assertNull(ToggleState.wordState(screen("Unlock editor"), "Block user", size))
    }
    @Test fun wordsInsideOtherWordsDoNotCount() {
        assertNull(ToggleState.wordState(screen("x"), "Clockwise", size))
        assertNull(ToggleState.wordState(screen("x"), "Dislike", size))
    }
    @Test fun afterTheTapTheOppositeWordMustAppear() {
        val before = ToggleState.wordState(screen("Lock editor"), "Lock editor", size)!!
        val ok = ToggleState.wordState(screen("Unlock editor"), "Lock editor", size)
        assertTrue(ToggleState.afterNote(before, ok).contains("locked"))
        assertFalse(ToggleState.afterNote(before, ok).startsWith("UNCONFIRMED"))
        val same = ToggleState.wordState(screen("Lock editor"), "Lock editor", size)
        assertTrue(ToggleState.afterNote(before, same).startsWith("UNCONFIRMED"))
        assertTrue(ToggleState.afterNote(before, null).startsWith("UNCONFIRMED"))
    }
    @Test fun invisibleOrEditableLabelsAreNotButtons() {
        val field = SwNode(children = listOf(SwNode(text = "Lock editor", bounds = Bounds(0, 0, 0, 0), clickable = true)))
        val ws = ToggleState.wordState(field, "Unlock editor", size)!!
        assertNull(ToggleState.skipNote(ws))
    }
}
