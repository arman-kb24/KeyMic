package app.keymic

import app.keymic.Mixer.W

/**
 * Persian mode writes an English word as it sounds: «فیچر», «میتینگ». The same sentence is heard again by ears that lean toward
 * English, and where one of them wrote an English word at the same moment that also sounds the same, that word takes the
 * place of its Persian spelling. An everyday Persian word never changes («راستی» once came out as «rusty»), and another word Persian knows changes only when the sounds are equal, so Persian stays Persian.
 * Measured on 37 English words in Persian speech: 25 instead of 0 come out in English letters, and one comes out as a wrong English word.
 */
class Swap(private val english: Set<String>, private val persian: Set<String>, private val everyday: Set<String> = emptySet(), private val loan: Map<String, String> = emptyMap()) {
    companion object {
        /** How far each ear leans toward English; null is the English mode itself. */
        val EARS = listOf(0.7f, null, 0.6f, 0.8f)
        private const val FAR = 0.34
        private val sound = mapOf('ب' to "b", 'پ' to "p", 'ت' to "t", 'ط' to "t", 'ث' to "s", 'س' to "s", 'ص' to "s", 'ج' to "j", 'چ' to "c", 'خ' to "x", 'د' to "d", 'ذ' to "z", 'ز' to "z", 'ض' to "z", 'ظ' to "z", 'ژ' to "j",
            'ر' to "r", 'ش' to "S", 'غ' to "g", 'ق' to "g", 'ف' to "f", 'ک' to "k", 'گ' to "g", 'ل' to "l", 'م' to "m", 'ن' to "n")
        private val endings = listOf("هاشون", "هامون", "هاتون", "هایی", "های", "هاش", "هام", "ها", "شون", "مون", "تون", "رو", "ام", "ای", "اش", "ات", "ه", "ی", "و", "م", "ش")
        private val spelling = listOf("ght" to "t", "tion" to "Sn", "sion" to "jn", "ture" to "Cr", "tch" to "C", "sch" to "sk", "ch" to "C", "ph" to "f", "sh" to "S", "ck" to "k", "qu" to "k", "th" to "t", "dg" to "j", "x" to "ks",
            "ce" to "s", "ci" to "s", "cy" to "s", "ge" to "j", "kn" to "n", "wr" to "r", "c" to "k", "C" to "c", "q" to "k")
        private fun once(s: String) = s.replace(Regex("(.)\\1+"), "$1")
        fun ofPersian(w: String) = once(w.replace("\u200c", "").mapIndexed { i, c -> if (c == 'و' && i == 0) "v" else sound[c] ?: "" }.joinToString(""))
        fun ofEnglish(word: String): String {
            var w = word.lowercase().filter { it in 'a'..'z' }
            for ((a, b) in spelling) w = w.replace(a, b)
            val v = w.isNotEmpty() && w[0] in "wv"
            return once((if (v) "v" else "") + (if (v) w.drop(1) else w).filter { it in "bptsjkdzrSfglmnc" })
        }
        fun apart(a: String, b: String): Double {
            if (a.isEmpty() && b.isEmpty()) return 1.0
            var r = IntArray(b.length + 1) { it }
            for (i in a.indices) { val n = IntArray(b.length + 1); n[0] = i + 1; for (j in b.indices) n[j + 1] = minOf(r[j + 1] + 1, n[j] + 1, r[j] + if (a[i] == b[j]) 0 else 1); r = n }
            return r[b.length].toDouble() / maxOf(a.length, b.length)
        }
        private val marks = Regex("[،.؟!,?]*$")
        private fun latin(w: String) = w.any { it.isLetter() } && w.all { it in 'a'..'z' || it in 'A'..'Z' || it in "'’.,?!-" }
    }

    private class Vote(val far: Double, val word: String, val end: String)

    /** The words of one ear that count: known English words, and from the English mode no names («Boston» for «باستان»). */
    private fun counts(ear: List<W>, names: Boolean) = ear.filterIndexed { i, w ->
        latin(w.text) && w.text.lowercase().filter { it in 'a'..'z' || it == '\'' } in english && (names || !w.text[0].isUpperCase() || i == 0 || ear[i - 1].text.last() in ".?!")
    }

    private val ranks = HashMap<String, Int>()
    /** The place of a word among the commonest of its language; both lists come in that order. */
    fun rank(lists: Pair<List<String>, List<String>>): Swap { lists.first.forEachIndexed { i, w -> ranks.putIfAbsent("en:$w", i) }; lists.second.forEachIndexed { i, w -> ranks.putIfAbsent("fa:$w", i) }; return this }
    fun rankOf(lang: String, w: String) = ranks[lang + ":" + w.replace(marks, "").lowercase()]
    /** Is it an English word at all, and longer than a mumble? */
    fun knows(w: String) = w.count { it.isLetter() } >= 4 && w.lowercase().filter { it in 'a'..'z' || it == '\'' } in english
    private fun known(w: W): W? {
        val raw = w.text.replace(marks, "").replace("\u200c", ""); val mark = marks.find(w.text)!!.value
        loan[raw]?.let { return w.copy(text = it + mark) }
        for (s in endings) if (raw.endsWith(s) && raw.length > s.length + 2) loan[raw.dropLast(s.length)]?.let { return w.copy(text = it + "\u200c" + s + mark) }
        return null
    }

    /** [ears]: what each ear wrote, and whether it was the English mode. */
    fun words(first: List<W>, ears: List<Pair<List<W>, Boolean>>): List<W> {
        val votes = HashMap<Int, ArrayList<Vote>>()
        for ((ear, plain) in ears) for (e in counts(ear, !plain)) {
            val k = ofEnglish(e.text); if (k.length < 2) continue
            var best: Vote? = null; var at = -1
            for ((i, w) in first.withIndex()) {
                if (latin(w.text) || w.end < e.start - 0.3 || w.start > e.end + 0.3) continue
                val raw = w.text.replace(marks, ""); if (raw in everyday) continue
                for (s in listOf("") + endings.filter { raw.endsWith(it) && raw.length > it.length + 2 }) {
                    val q = ofPersian(raw.dropLast(s.length)); val d = apart(k, q)
                    if (d > FAR || d > 0 && (maxOf(k.length, q.length) < 4 || raw in persian)) continue
                    if (best == null || d < best.far) { best = Vote(d, e.text.filter { it.isLetter() || it == '\'' || it == '-' }, s); at = i }
                }
            }
            if (best != null) votes.getOrPut(at) { ArrayList() }.add(best)
        }
        return first.mapIndexed { i, w ->
            // «فیچر» can only be «feature»: such spellings are known by heart and need no second hearing.
            if (votes[i] == null) return@mapIndexed known(w) ?: w
            val v = votes[i]?.groupBy { it.word.lowercase() }?.values?.minWithOrNull(compareBy({ -it.size }, { g -> g.minOf { it.far } }))?.minByOrNull { it.far } ?: return@mapIndexed w
            val name = v.word.drop(1) != v.word.drop(1).lowercase()             // «iPhone» and «USB» keep their capitals
            w.copy(text = (if (name) v.word else v.word.lowercase()) + (if (v.end.isEmpty()) "" else "\u200c" + v.end) + marks.find(w.text)!!.value)
        }
    }
}
