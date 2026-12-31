package app.keymic

import app.keymic.Tongue.Said
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The percentages are those the detector really gave: first what 2 s sounded like, then what 3 s did. */
class TongueTest {
    /** Stands in for the detector's judgement of both sides: best at the true change. */
    private fun near(x: Double) = { c: Double -> (100 - 40 * kotlin.math.abs(c - x)).toInt() }
    private fun said(s: String) = s.split("/").zip(listOf(2.0, 3.0)).map { (x, w) -> Said(x.take(2), x.drop(2).toInt(), w) }
    /** One verdict every half second from [from] on; answers when it changed and to what. */
    private fun run(t: Tongue, from: Double, vararg v: String): Pair<Double, String>? { v.forEachIndexed { i, x -> val now = from + i * 0.5; t.hear(said(x), now, false)?.let { return now to it } }; return null }

    @Test fun aRealChangeIsHeardSoon() {
        val r = run(Tongue("fa"), 8.0, "fa73/fa68", "fa88/fa69", "en2/fa61", "en19/fa86", "en39/en17", "en64/en51", "en67/en42", "en34/en75")
        assertEquals(11.0 to "en", r)                                     // the English began at 8.5
    }
    @Test fun persianWithEnglishWordsNeverChanges() =
        assertNull(run(Tongue("fa"), 11.0, "fa83/fa92", "fa74/fa89", "fa79/fa81", "en2/fa74", "en5/fa73", "en3/en5", "fa1/en0", "fa82/fa63", "fa43/en6", "fa51/fa45", "en9/fa39", "en9/fa62", "fa56/fa18"))
    @Test fun oneOddVerdictChangesNothing() = assertNull(run(Tongue("fa"), 5.0, "fa80/fa90", "en60/en44", "fa30/fa60", "en58/en30", "fa70/fa70"))
    @Test fun whenNothingIsWrittenOneVerdictIsEnough() { assertEquals("fa", Tongue("en").hear(said("fa49/fa30"), 2.0, true)); assertNull(Tongue("en").hear(said("fa49/fa30"), 2.0, false)) }
    @Test fun theChangeIsCutInThePause() {
        val pcm = FloatArray(12 * 16000) { if (it in (8.3 * 16000).toInt()..(8.8 * 16000).toInt()) 0.0002f else if (it % 2 == 0) 0.2f else -0.2f }
        val t = Tongue("fa"); run(t, 8.0, "fa73/fa68", "fa88/fa69", "en2/fa61", "en19/fa86", "en39/en17", "en64/en51", "en67/en42")
        val c = t.cut(pcm, 0.0, 0.0, near(8.6)); assertTrue("$c", c in 8.3..8.8)
    }
    @Test fun aWrongStartIsHeardAgainFromTheBeginning() { val t = Tongue("en"); run(t, 1.0, "fa55/fa55", "fa55/fa55"); assertEquals(0.0, t.cut(FloatArray(32000), 0.0, 0.0, near(0.0)), 0.0) }
    @Test fun aLateVerdictStillFindsThePauseBeforeTheChange() {        // Persian began at 25.0 and was cut at 26.7, which lost its first words
        val pcm = FloatArray(29 * 16000) { if (it in (24.1 * 16000).toInt()..(25.0 * 16000).toInt()) 0.0002f else if (it % 2 == 0) 0.2f else -0.2f }
        val t = Tongue("en"); run(t, 24.0, "en39/en60", "en24/en56", "en74/en37", "en12/en8", "fa17/en10", "fa28/en7", "fa26/fa21", "en9/fa26", "en6/fa51", "fa83/fa37", "fa89/fa13")
        val c = t.cut(pcm, 0.0, 21.6, near(25.0)); assertTrue("$c", c in 24.1..25.0)
    }
    @Test fun aCommaIsNotTheChange() {                                  // «Hey, are you still…» was cut after its comma, because that was the quietest moment
        val pcm = FloatArray(13 * 16000) { val x = it / 16000.0; if (x in 9.7..9.85) 0f else if (x in 9.0..9.4) 0.0002f else if (it % 2 == 0) 0.2f else -0.2f }
        val t = Tongue("fa"); run(t, 9.0, "fa96/fa94", "fa96/fa95", "fa88/fa93", "fa59/fa87", "en42/en38", "en56/en16", "en83/en59")
        val c = t.cut(pcm, 0.0, 0.0, near(9.4)); assertTrue("$c", c in 9.0..9.45)
    }
    @Test fun aLongerPauseAfterTheFirstNewWordsIsNotTheChange() {       // «سلام، خوبی؟» stands before a longer pause than the one between the languages
        val pcm = FloatArray(19 * 16000) { val x = it / 16000.0; if (x in 15.7..16.05 || x in 16.95..17.45) 0.0002f else if (it % 2 == 0) 0.2f else -0.2f }
        val t = Tongue("en"); run(t, 15.0, "en66/en79", "en61/en80", "en67/en76", "en24/en39", "en7/en46", "fa16/en34", "fa70/fa13", "fa93/fa87")
        val c = t.cut(pcm, 0.0, 9.4, near(16.05)); assertTrue("$c", c in 15.6..16.1)
    }
    @Test fun aShortBeginningInTheFirstLanguageIsKept() {                 // «بهش گفتم I will call you back later»: English is heard first, but it did not begin at 0
        val pcm = FloatArray(4 * 16000) { val x = it / 16000.0; if (x in 0.9..1.05) 0f else if (it % 2 == 0) 0.2f else -0.2f }
        val t = Tongue("fa"); run(t, 1.5, "en27/en27", "en62/en62", "en92/en76")
        val c = t.cut(pcm, 0.0, 0.0, near(1.05)); assertTrue("$c", c in 0.9..1.1)
    }
    private fun h(s: String) = s.split(" ").map { x -> x.split(":").let { Tongue.Heard(it[0], it[1].toInt(), it[2].toInt()) } }
    @Test fun oneShortWordIsJudgedByWhoWroteIt() {
        assertEquals("en", Tongue.judge(h("fa:-9900:0 en:-179:4"), "fa")); assertEquals("fa", Tongue.judge(h("en:-9900:0 fa:-6:1"), "en"))
        assertEquals("fa", Tongue.judge(h("en:-116:5 fa:-6:2"), "en"))
    }
    @Test fun whenNobodyWroteTheLanguageStays() = assertEquals("fa", Tongue.judge(h("fa:-9900:0 en:-9900:0"), "fa"))
    @Test fun aNearTieStaysWithTheLanguageInUse() = assertEquals("fa", Tongue.judge(h("fa:-60:3 en:-40:3"), "fa"))
    @Test fun aSureLanguageAsksNobodyElse() { assertTrue(Tongue.plain(Tongue.Heard("fa", -21, 10))); assertTrue(!Tongue.plain(Tongue.Heard("fa", -6, 2))); assertTrue(!Tongue.plain(Tongue.Heard("fa", -325, 9))) }
    @Test fun goodWordsAreNeverTakenAwayByAnotherLanguage() {              // ten Persian words and an English end in one breath
        assertTrue(!Tongue.whole(10, h("fa:-60:14")[0], h("en:-20:12")[0])); assertTrue(!Tongue.whole(3, h("fa:-90:5")[0], h("en:-10:9")[0]))
    }
    @Test fun aPoorGuessOrNothingMayBeWrittenAgain() {
        assertTrue(Tongue.whole(0, h("fa:-9900:0")[0], h("en:-90:4")[0])); assertTrue(Tongue.whole(1, h("fa:-50:2")[0], h("en:-40:3")[0])); assertTrue(Tongue.whole(3, h("fa:-170:4")[0], h("en:-30:8")[0]))
    }
    @Test fun aCommonWordBeatsARareOne() {
        assertEquals("en", Tongue.common("fa", 9000, "en", 40)); assertEquals("fa", Tongue.common("en", null, "fa", 60)); assertNull(Tongue.common("fa", 200, "en", 300)); assertNull(Tongue.common("fa", 9000, "en", null))
    }
}
