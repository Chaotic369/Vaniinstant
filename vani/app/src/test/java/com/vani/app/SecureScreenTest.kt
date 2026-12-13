package com.vani.app

import com.vani.app.executor.SecureScreen
import com.vani.app.executor.VisionState
import com.vani.app.executor.HandOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F24: secure-screen detection and hand-over rules. */
class SecureScreenTest {
    @Test fun blackAndFlatPicturesAreBlank() {
        assertTrue(SecureScreen.uniform(IntArray(1000) { 0xFF000000.toInt() }))
        assertTrue(SecureScreen.uniform(IntArray(1000) { 0xFFFFFFFF.toInt() }))
    }

    @Test fun aScreenWithContentIsNotBlank() {
        assertFalse(SecureScreen.uniform(IntArray(1000) { if (it % 20 == 0) -1 else 0xFF000000.toInt() }))
        assertFalse(SecureScreen.uniform(IntArray(0)))
    }

    @Test fun verdictExpiresAndBelongsToOneApp() {
        VisionState.mark("bank", true, 1000)
        assertEquals(true, VisionState.known("bank", 1500))
        assertNull(VisionState.known("other", 1500))
        assertNull(VisionState.known("bank", 1000 + VisionState.TTL_MS + 1))
    }

    @Test fun handOverSaysWhatToDo() {
        val e = HandOver("x")
        assertTrue(e.message!!.contains(SecureScreen.HAND_OVER))
        assertTrue(e.message!!.startsWith("FAILED"))
    }
}
