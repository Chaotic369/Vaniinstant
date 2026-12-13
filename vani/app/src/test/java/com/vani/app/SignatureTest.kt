package com.vani.app

import com.vani.app.executor.Bounds
import com.vani.app.executor.signature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SignatureTest {
    private fun screen(vararg texts: String) =
        TNode(children = texts.mapIndexed { i, t -> TNode(text = t, bounds = Bounds(0, i * 100, 500, i * 100 + 90)) }).signature()

    @Test fun tickingTextIsNotAChange() {
        assertEquals(screen("9:41", "Play"), screen("9:42", "Play"))
        assertEquals(screen("0:12 / 3:45", "5 sec ago"), screen("0:13 / 3:45", "6 sec ago"))
        assertEquals(screen("10:15:09 PM"), screen("10:15:10 PM"))
    }

    @Test fun realChangesStillCount() {
        assertNotEquals(screen("Play"), screen("Pause"))
        assertNotEquals(screen("5"), screen("6"))
        assertNotEquals(screen("Menu"), screen("Menu", "Settings"))
        assertNotEquals(screen("Meet at 5:00"), screen("Meet at 6:00"))
    }
}
