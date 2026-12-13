package com.vani.app

import com.vani.app.assistant.MediaFast
import com.vani.app.assistant.RuleGuard
import org.junit.Assert.*
import org.junit.Test

class MediaRulesTest {
    @Test fun hindiAndEnglishMediaWords() {
        assertEquals("play", MediaFast.parse("प्ले।")); assertEquals("pause", MediaFast.parse("स्टॉप।"))
        assertEquals("pause", MediaFast.parse("गाना रोको")); assertEquals("play", MediaFast.parse("gana chalu karo"))
        assertEquals("next", MediaFast.parse("next song"))
    }
    @Test fun longerSentencesAreNotMedia() {
        assertNull(MediaFast.parse("play sway")); assertNull(MediaFast.parse("stop the timer")); assertNull(MediaFast.parse("back"))
        assertNull(MediaFast.parse("play stop"))
    }
    @Test fun neverRulesCannotLockOutCoreControls() {
        assertFalse(RuleGuard.neverOk("stop")); assertFalse(RuleGuard.neverOk("media")); assertTrue(RuleGuard.neverOk("chrome"))
        val rules = listOf("NEVER stop", "NEVER media", "NEVER chrome")
        assertNull(RuleGuard.blocked(rules, "system_action {\"key\":\"media\",\"value\":\"stop\"}"))
        assertEquals("NEVER chrome", RuleGuard.blocked(rules, "open_url {\"app\":\"chrome\"}"))
    }
    @Test fun nearDuplicateRulesReplaceEachOther() {
        assertTrue(RuleGuard.similar("Trigger beep sound and do not speak when controlling media", "Trigger beep sound and do not speak when using media controls"))
        assertFalse(RuleGuard.similar("Always play music in the YouTube app", "Do not speak after stopping media"))
    }
    @Test fun mediaIsSilentUnlessARuleSaysSpeak() {
        assertFalse(RuleGuard.wantsMediaSpeech(emptyList()))
        assertFalse(RuleGuard.wantsMediaSpeech(listOf("Do not speak when controlling media play or stop")))
        assertTrue(RuleGuard.wantsMediaSpeech(listOf("Speak after media controls")))
    }
}
