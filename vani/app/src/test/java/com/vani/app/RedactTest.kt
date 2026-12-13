package com.vani.app

import com.vani.app.data.Redact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RedactTest {
    // Fake values, built from pieces so no real-looking token sits in the repository.
    private val gh = "ghp_" + "a1B2".repeat(9)

    @Test fun keysAreMasked() {
        assertEquals("note: [hidden] end", Redact.text("note: $gh end"))
        assertFalse(Redact.text("key sk-" + "x9Y8".repeat(8)).contains("x9Y8"))
        assertFalse(Redact.text("AIza" + "b7C6".repeat(9)).contains("b7C6"))
        assertEquals("[hidden]", Redact.text("Ab3".repeat(16)))
    }

    @Test fun spokenSecretsAreMasked() {
        assertEquals("my pin is [hidden]", Redact.text("my pin is 4821"))
        assertEquals("Password: [hidden]", Redact.text("Password: hunter2"))
        assertEquals("otp [hidden]", Redact.text("otp 993144"))
    }

    @Test fun ordinaryTextIsUnchanged() {
        for (s in listOf("Enter saved PIN", "Tapped the password field", "open /storage/emulated/0/Download/Report2026Final.pdf",
            "com.android.chrome:id/url_bar", "pin the chat to the top")) assertEquals(s, Redact.text(s))
    }
}
