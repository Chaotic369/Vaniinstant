package com.vani.app

import com.vani.app.assistant.*
import com.vani.app.data.AppDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Instant stream: commands run the moment they are complete, in order, while the text keeps growing. */
class InstantStreamTest {
    private class Lex : Lexicon {
        val apps = listOf(AppDef("yt", "YouTube"), AppDef("ytm", "YouTube Music"), AppDef("wa", "WhatsApp"), AppDef("maps", "Maps"))
        private fun sq(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        override val phrases: List<Pair<List<String>, String>> = listOf(listOf("go", "home") to "home", listOf("go", "back") to "back")
        override fun runOf(run: String): InstantStep? = LocalControls.match(run)?.let { c -> StreamControls.accept(run, c)?.first?.let { InstantStep.Ctl(it) } }
        override fun control(seg: String) = LocalControls.match(seg)?.let { StreamControls.accept(seg, it) }
        override fun app(key: String, verb: Boolean) = apps.firstOrNull { sq(it.label) == key }
        override fun longer(key: String) = apps.any { sq(it.label).startsWith(key) && sq(it.label) != key }
    }

    private fun label(s: InstantStep) = when (s) {
        is InstantStep.Open -> "open:${s.app.label}"
        is InstantStep.Ctl -> "ctl:${s.control.tool}"
        is InstantStep.Act -> "act"
        is InstantStep.Search -> "search:${s.query}|${s.target}|${s.play}"
    }

    private fun engine(out: MutableList<String>) = StreamEngine(InstantGrammar { Lex() }) { out += label(it) }

    @Test fun commandsRunWhileTheSentenceGrows() {
        val out = mutableListOf<String>(); val e = engine(out)
        var acc = ""
        for (w in "open whatsapp then search lofi songs then go home".split(" ")) { acc = "$acc $w".trim(); e.set(acc) }
        e.end()
        assertEquals(listOf("open:WhatsApp", "search:lofi songs|null|false", "ctl:global_action"), out)
    }

    @Test fun openRunsAtOnceWhenNoLongerNameExists() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("open whatsapp")
        assertEquals(listOf("open:WhatsApp"), out)
    }

    @Test fun shortNameWaitsForALongerSibling() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("open youtube"); assertEquals(emptyList<String>(), out)
        e.set("open youtube music"); assertEquals(listOf("open:YouTube Music"), out)
    }

    @Test fun shortNameRunsOnTheNextWordThatDoesNotExtendIt() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("open youtube and"); assertEquals(listOf("open:YouTube"), out)
    }

    @Test fun shortNameRunsOnEndOfSpeech() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("open youtube"); e.end(); assertEquals(listOf("open:YouTube"), out)
    }

    @Test fun flushRunsOpenStepsWithoutClearingAndEndDoesNotRepeat() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("search lofi"); assertEquals(emptyList<String>(), out)
        e.flush(); assertEquals(listOf("search:lofi|null|false"), out)
        val r = e.end("search lofi"); assertEquals(1, out.size); assertEquals("", r.rest)
    }

    @Test fun revisedTranscriptNeitherRepeatsNorLosesACommand() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("open you tube"); e.set("open youtube"); e.set("open youtube and open whatsapp"); e.set("opened YouTube, and open WhatsApp")
        e.end()
        assertEquals(listOf("open:YouTube", "open:WhatsApp"), out)
    }

    @Test fun transcriptionChunksAreAppended() {
        val out = mutableListOf<String>(); val e = engine(out)
        for (c in listOf("open", " what", "sapp", " and", " vol", "ume", " up")) e.add(c)
        e.end()
        assertEquals(listOf("open:WhatsApp", "ctl:system_action"), out)
    }

    @Test fun searchStopsAtTheNextCommandNotAtTheWordAnd() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("search tom and jerry"); assertEquals(emptyList<String>(), out)
        e.set("search tom and jerry open whatsapp"); assertEquals(listOf("search:tom and jerry|null|false", "open:WhatsApp"), out)
    }

    @Test fun searchNamesThePlace() {
        val a = mutableListOf<String>(); engine(a).also { it.set("search lofi on youtube"); it.end() }
        assertEquals(listOf("search:lofi|youtube|false"), a)
        val b = mutableListOf<String>(); engine(b).also { it.set("search youtube for cats and then go home") }
        assertEquals(listOf("search:cats|youtube|false", "ctl:global_action"), b)
        val c = mutableListOf<String>(); engine(c).also { it.set("play despacito"); it.end() }
        assertEquals(listOf("search:despacito|null|true"), c)
    }

    @Test fun messagesAndTypingGoToTheNormalPath() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("open whatsapp and send hi to mom"); val r = e.end()
        assertEquals(listOf("open:WhatsApp"), out); assertEquals("send hi to mom", r.rest)
    }

    @Test fun ordinaryTalkDoesNotFire() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("the flash is too bright today"); e.end()
        assertEquals(emptyList<String>(), out)
    }

    @Test fun flashWaitsForOnOrOff() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("flash"); assertEquals(emptyList<String>(), out)
        e.set("flash off"); assertEquals(listOf("ctl:system_action"), out)
    }

    @Test fun numbersWaitUntilTheyAreFinished() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("volume to 5"); assertEquals(emptyList<String>(), out)
        e.set("volume to 50 and go home"); assertEquals(listOf("ctl:system_action", "ctl:global_action"), out)
    }

    @Test fun wordsNoStepTookAreKept() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("what is the battery and open whatsapp"); val r = e.end()
        assertEquals(listOf("open:WhatsApp"), out); assertEquals("what is the battery", r.rest)
    }

    @Test fun eachUtteranceStartsClean() {
        val out = mutableListOf<String>(); val e = engine(out)
        e.set("go home"); e.end(); e.set("go back"); e.end()
        assertEquals(listOf("ctl:global_action", "ctl:global_action"), out)
    }

    @Test fun searchGoesToTheAppThatIsOpen() {
        assertEquals("https://www.youtube.com/results?search_query=lofi+songs", SearchRoute.resolve("lofi songs", null, "com.google.android.youtube", false)?.url)
        assertEquals("https://open.spotify.com/search/lofi", SearchRoute.resolve("lofi", null, "com.spotify.music", true)?.url)
        assertEquals("https://www.youtube.com/results?search_query=x", SearchRoute.resolve("x", null, null, true)?.url)   // "play X" with nothing open: YouTube
        assertNull(SearchRoute.resolve("x", null, "com.android.chrome", false))                                          // plain search: the normal web search
        assertEquals("https://www.google.com/maps/search/?api=1&query=cafe", SearchRoute.resolve("cafe", "maps", "com.google.android.youtube", false)?.url)   // a named place beats the open app
    }
}
