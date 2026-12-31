package app.keymic

import kotlin.math.max
import kotlin.math.min

/**
 * Tells when the speaker went over to another language, and where in the sound that happened. Every half second it is told what
 * the last two and three seconds sounded like. On 160 s of Persian with English words in it the detector never gave
 * English more than 10 in 100, and a real change passes 55 within two to four seconds.
 * Pure logic, no Android in it: TongueTest.kt runs it.
 */
class Tongue(val lang: String) {
    /** What the last [window] seconds sounded like. */
    data class Said(val code: String, val percent: Int, val window: Double)
    private var other = ""; private var times = 0; private var from = 0.0; private var till = 0.0
    private var heard = 0.0                                             // when it was last surely heard
    private var mine = false                                            // the first language was really heard in this stretch

    /** [mute]: our own language wrote nothing lately, which is a sign by itself. Answers the new language once it is sure. */
    fun hear(said: List<Said>, now: Double, mute: Boolean): String? {
        if (said.any { it.code == lang && it.percent >= SURE }) { mine = true; heard = now }
        val s = said.filter { it.code != lang }.maxByOrNull { it.percent }
        if (s == null || s.percent < MAYBE || said.any { it.code == lang && it.percent >= s.percent }) { other = ""; times = 0; return null }
        if (s.code != other) { other = s.code; times = 0; from = max(now - s.window - 2, heard - 1.5); till = now - s.window * 0.35 }
        if (s.percent >= SURE) times++
        return if (times >= 2 || mute && (times >= 1 || s.percent >= MUTE)) other else null
    }

    /**
     * Where the new language begins, in seconds, never before [least]. The pauses around the change are the candidates, and
     * [fit] says how well one parts the two languages: how surely the sound before it is the old one and that after it the new one.
     */
    fun cut(pcm: FloatArray, start: Double, least: Double, fit: (Double) -> Int): Double {
        val lo = max(least, start).let { if (mine) max(it, from) else it }; val hi = min(till, start + pcm.size / RATE)
        val all = pauses(pcm, start, lo, hi).toMutableList()
        if (!mine) all.add(0, least)                                    // it may never have been the first language: then all of it is the new one
        if (all.isEmpty()) return lo
        return all.maxByOrNull { fit(it) }!!
    }

    /** The ends of the four longest pauses between [lo] and [hi]; without any pause, the quietest moment. */
    private fun pauses(pcm: FloatArray, start: Double, lo: Double, hi: Double): List<Double> {
        val step = (RATE / 20).toInt(); val a = ((lo - start) * RATE).toInt(); val n = (((hi - lo) * RATE).toInt()) / step
        if (n < 1) return emptyList()
        val loud = DoubleArray(n) { i -> var e = 0.0; for (k in a + i * step until min(pcm.size, a + (i + 1) * step)) e += pcm[k] * pcm[k]; e }
        val quiet = loud.average() * 0.05; val found = ArrayList<Pair<Int, Int>>(); var run = 0
        for (i in 0..n) if (i < n && loud[i] <= quiet) run++ else { if (run >= 2) found.add(run to i); run = 0 }
        if (found.isEmpty()) found.add(1 to loud.indices.minByOrNull { loud[it] }!!)
        return found.sortedByDescending { it.first }.take(4).map { lo + max(0, it.second - 1) * step / RATE }   // a breath before the first new word
    }
    /** How sure the recogniser is of one stretch in [code]: the mean log-probability of what it wrote, times 100, and how many pieces that was. */
    data class Heard(val code: String, val sure: Int, val pieces: Int)
    companion object {
        /** Nothing else needs to be asked: the language in use wrote enough and was sure of it. */
        fun plain(h: Heard) = h.pieces >= 3 && h.sure > -45
        /**
         * Which language a stretch between two pauses was in. In a wrong language the recogniser mostly writes nothing at all, so
         * this also works on one single word, where the detector is blind. When two languages wrote something, [now], the one in use, is believed a little more.
         */
        fun judge(all: List<Heard>, now: String): String = all.filter { it.pieces > 0 }.maxByOrNull { it.sure + if (it.code == now) 60 else 0 }?.code ?: now
        /**
         * May the whole stretch be written again in the other language? Only when hardly anything stands there, or when the old
         * words were a poor guess and the new language is sure. Good words are never taken away: then only the sound after the last of them is asked.
         */
        fun whole(words: Int, old: Heard, new: Heard) = words <= 1 || old.pieces == 0 || old.sure < -120 && new.sure > -60 && new.pieces >= old.pieces
        /** Both languages claim one short word: the one in which it is a common word wins («yes» against «یاس»). Null when that settles nothing. Ranks count from 0, null is unknown. */
        fun common(now: String, nowRank: Int?, other: String, otherRank: Int?): String? {
            val a = nowRank ?: 40_000; val b = otherRank ?: 40_000
            return if (minOf(a, b) > 3000) null else if (a * 5 < b) now else if (b * 5 < a) other else null
        }
        const val RATE = 16000.0; const val SURE = 55; const val MUTE = 45; const val MAYBE = 40
    }
}
