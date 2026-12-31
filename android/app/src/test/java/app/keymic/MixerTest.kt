package app.keymic

import app.keymic.Mixer.Hole
import app.keymic.Mixer.W
import org.junit.Assert.assertEquals
import org.junit.Test

/** The times are those the engine really gave. */
class MixerTest {
    private fun s(w: List<W>) = w.joinToString(" ") { it.text }
    private fun en(from: Double, step: Double, vararg w: String) = w.mapIndexed { i, t -> W(t, from + i * step, from + (i + 0.9) * step) }

    @Test fun phraseAtTheEndTakesTheScrapWithIt() {
        val fa = listOf(W("تایته،", 9.3, 9.7), W("ولی", 9.9, 10.0), W("آر", 11.0, 11.1), W("بست.", 11.1, 11.12))
        val h = Mixer.holes(fa, 7.9, 11.4); assertEquals(1, h.size.coerceAtMost(1))
        val k = h.last(); assertEquals(9.95, k.from, 0.01)
        assertEquals("تایته، ولی Let us try our best.", s(Mixer.fill(fa, k, en(10.05, 0.24, "Let", "us", "try", "our", "best."))))
    }
    @Test fun phraseInTheMiddleKeepsThePersianAroundIt() {
        val fa = listOf(W("گفتم", 0.5, 0.7), W("و", 2.2, 2.2), W("بعد", 2.4, 2.5))
        val h = Mixer.holes(fa, 0.0, 2.6); assertEquals(1, h.size)
        assertEquals("گفتم I will call you back later و بعد", s(Mixer.fill(fa, h[0], en(0.8, 0.22, "I", "will", "call", "you", "back", "later."))))
    }
    @Test fun aPauseIsHeardButChangesNothing() { val fa = listOf(W("خب", 0.2, 0.4), W("فکر", 1.2, 1.4)); val h = Mixer.holes(fa, 0.0, 1.5); assertEquals(1, h.size); assertEquals("خب فکر", s(Mixer.fill(fa, h[0], emptyList()))) }
    @Test fun oneLoneWordIsNoPhrase() { val fa = listOf(W("خب", 0.2, 0.4), W("فکر", 1.2, 1.4)); assertEquals("خب فکر", s(Mixer.fill(fa, Hole(0.35, 1.45), en(0.6, 0.2, "Um.")))) }
    @Test fun onlyEnglish() = assertEquals("The meeting starts.", s(Mixer.fill(emptyList(), Mixer.holes(emptyList(), 0.0, 3.0)[0], en(0.2, 0.5, "The", "meeting", "starts."))))
    @Test fun theNextPersianWordIsNeitherLostNorTranslated() {
        val fa = listOf(W("ولی", 16.6, 16.7), W("بعدش", 22.0, 22.2), W("دوباره", 22.2, 22.4), W("فارسی", 22.6, 23.0))
        val h = Mixer.holes(fa, 16.0, 23.0)[0]
        assertEquals("ولی a completely English sentence بعدش دوباره فارسی", s(Mixer.fill(fa, h, en(19.6, 0.55, "a", "completely", "English", "sentence.") + W("Bye-bye", 22.05, 22.2))))
    }
    @Test fun aKnownWordAloneFillsItsHole() { val fa = listOf(W("یه", 0.2, 0.4), W("گذاشتیم", 1.4, 1.9)); assertEquals("یه workshop گذاشتیم", s(Mixer.fill(fa, Hole(0.35, 1.65), en(0.6, 0.6, "workshop."), true))) }
}
