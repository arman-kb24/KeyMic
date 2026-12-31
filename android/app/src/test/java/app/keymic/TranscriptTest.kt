package app.keymic

import org.junit.Assert.assertEquals
import org.junit.Test

/** What stands in the field after each of the engine's events, with a pretend field. */
class TranscriptTest {
    private var field = ""
    private fun put(t: Transcript, json: String) {
        if (t.live.isNotEmpty() && !field.endsWith(t.live)) t.letGo(field.isNotEmpty() && !field.last().isWhitespace())
        val e = t.edits(json); field = field.dropLast(e.erase) + e.type
    }
    private fun words(s: String, at: Int = 0) = s.split(" ").filter { it.isNotEmpty() }.mapIndexed { i, w -> """{"text":"$w","start":${at + i},"end":${at + i}.8}""" }.joinToString(",", "[", "]")
    private fun open(s: String, tail: String = "") = """[{"type":"partial","open":${words(s)},"tail":${words(tail)}}]"""
    private fun commit(s: String, next: String = "") = """[{"type":"commit","words":${words(s)}},{"type":"partial","open":${words(next)},"tail":[]}]"""

    @Test fun growsAndCorrectsInPlace() {
        val t = Transcript(false)
        put(t, open("باش")); assertEquals("باش", field)
        put(t, open("باشه دوستم", "گرف")); assertEquals("باشه دوستم گرف", field)
        put(t, commit("باشه دوستم، گرفتم.")); assertEquals("باشه دوستم، گرفتم.", field)
        put(t, open("بعد")); assertEquals("باشه دوستم، گرفتم. بعد", field)
        put(t, commit("بعدا می‌گم.", "خب")); assertEquals("باشه دوستم، گرفتم. بعدا می‌گم. خب", field)
    }

    @Test fun startsWithASpaceOnlyAfterAWord() {
        field = "سلام"; put(Transcript(true), open("خوبی")); assertEquals("سلام خوبی", field)
        field = "سلام "; put(Transcript(false), open("خوبی")); assertEquals("سلام خوبی", field)
    }

    @Test fun onlyTheChangedEndIsRetyped() {
        val t = Transcript(false); t.edits(open("سلام خوبی"))
        assertEquals(Edit(1, "م"), t.edits(open("سلام خوبم")))
    }

    @Test fun sentMessageIsNotTypedAgain() {
        val t = Transcript(false)
        put(t, open("سلام خوبی")); field = ""                             // the message was sent in the middle
        put(t, open("سلام خوبی چه خبر")); assertEquals("چه خبر", field)      // only what was said after it
        put(t, commit("سلام خوبی چه خبر؟")); assertEquals("چه خبر؟", field)
    }

    @Test fun typingByHandInTheMiddleLosesNoWord() {
        val t = Transcript(false)
        put(t, open("سلام خوبی")); field += " علی"                       // a name is typed by hand and the speech goes on
        put(t, open("سلام خوبی امروز")); assertEquals("سلام خوبی علی امروز", field)
        put(t, commit("سلام، خوبی؟ امروز بیا.")); assertEquals("سلام خوبی علی امروز بیا.", field)
    }

    @Test fun joinedPiecesHaveNoSpace() {
        val t = Transcript(false)
        put(t, """[{"type":"partial","open":[{"text":"کتاب"}],"tail":[{"text":"ها","join":true}]}]"""); assertEquals("کتابها", field)
    }

    @Test fun brokenOrEmptyNewsChangesNothing() {
        val t = Transcript(false); put(t, open("سلام"))
        for (j in listOf("", "x", "[]", """[{"type":"eou","at":1,"p":0.9}]""")) put(t, j)
        assertEquals("سلام", field)
    }
    @Test fun anotherLanguageGoesOnAfterTheWordsThatStay() {
        val t = Transcript(false)
        fun w(x: String, a: Double) = """{"text":"$x","start":$a,"end":${a + 0.3}}"""
        t.edits("""[{"type":"partial","open":[${w("سلام", 0.5)},${w("هی", 2.0)}],"tail":[]}]""")
        assertEquals(Edit(3, ""), t.edits("""[{"type":"commit","words":[${w("سلام", 0.5)}]}]""")); t.restart(1.8)
        assertEquals(Edit(0, " Hey"), t.edits("""[{"type":"partial","open":[${w("Hey", 0.2)}],"tail":[]}]"""))
    }
    @Test fun aWordHeardAgainAfterTypingByHandIsNotDoubled() {          // «وسط چت hi چت مثلا»
        val t = Transcript(false)
        fun w(x: String, a: Double) = """{"text":"$x","start":$a,"end":${a + 0.3}}"""
        t.edits("""[{"type":"partial","open":[${w("وسط", 1.0)},${w("چت", 1.5)}],"tail":[]}]"""); t.letGo(true)
        assertEquals(Edit(0, " مثلا"), t.edits("""[{"type":"partial","open":[${w("وسط", 1.0)},${w("چت،", 1.8)},${w("مثلا", 2.2)}],"tail":[]}]"""))
    }
    @Test fun wordsGuessedBeforeAChangeAreNotWrittenTwice() {
        val t = Transcript(false)
        put(t, """[{"type":"commit","words":${words("دارم فارسی حرف می‌زنم.")}}]"""); t.restart(1.5); t.restart(0.5)     // the language in between wrote nothing
        put(t, open("حرف می‌زنم")); assertEquals("دارم فارسی حرف می‌زنم.", field)
        put(t, open("حرف می‌زنم و میگم", "که")); assertEquals("دارم فارسی حرف می‌زنم. و میگم که", field)
        put(t, commit("حرف می‌زنم و میگم که", "حرف")); assertEquals("دارم فارسی حرف می‌زنم. و میگم که حرف", field)
    }
    @Test fun withoutAChangeARepeatedWordIsWritten() {
        val t = Transcript(false); put(t, commit("نه نه")); put(t, commit("نه بابا", "")); assertEquals("نه نه نه بابا", field)
    }
}
