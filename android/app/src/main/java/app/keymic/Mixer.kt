package app.keymic

import org.json.JSONArray
import org.json.JSONObject

/**
 * Persian mode writes single English words well but leaves a whole English phrase out, so a hole stands in its times.
 * Each hole, and nothing else, is heard once more in English, and what comes back goes in. Persian text is never re-heard.
 * Pure logic, no Android in it: MixerTest.kt runs it.
 */
object Mixer {
    data class W(val text: String, val start: Double, val end: Double, val join: Boolean = false)
    data class Hole(val from: Double, val to: Double)
    private const val GAP = 0.7                                         // s without a word that are worth a second hearing
    private const val REACH = 0.25                                      // s a hole reaches into the word after it
    private const val LEAST = 2                                         // English words that make a phrase

    fun words(a: JSONArray?): List<W> = List(a?.length() ?: 0) { i -> a!!.getJSONObject(i).let { W(it.optString("text"), it.optDouble("start", 0.0), it.optDouble("end", 0.0), it.optBoolean("join")) } }
    fun json(l: List<W>) = JSONArray().also { a -> l.forEach { a.put(JSONObject().put("text", it.text).put("start", it.start).put("end", it.end).put("join", it.join)) } }

    /** The stretches of [from]..[to] in which Persian wrote nothing. Each reaches a little into its neighbours, so no word is cut. */
    fun holes(l: List<W>, from: Double, to: Double): List<Hole> {
        val out = ArrayList<Hole>(); var at = from
        for (w in l + W("", to, to)) {
            if (w.start - at > GAP) out.add(Hole(maxOf(from, at - 0.05), minOf(to, w.start + REACH)))
            at = maxOf(at, w.end)
        }
        return out
    }

    /** Puts [english], heard in [hole], in its place. Persian words around it stay; only a scrap of one or two short words that ends the text right where the phrase ends was Persian's guess at the phrase, and goes. */
    fun fill(l: List<W>, hole: Hole, english: List<W>, lone: Boolean = false): List<W> {
        if (english.any { w -> w.text.any { it.isLetter() && it !in 'a'..'z' && it !in 'A'..'Z' } }) return l
        val next = hole.to - REACH                                      // where the hole really ended
        val before = l.filter { it.start < hole.from + 0.06 }; var after = l.drop(before.size)
        val scrap = !lone && after.isNotEmpty() && after.size <= 2 && after.last().end <= hole.to + 0.05 && english.isNotEmpty() && english.last().end > after.first().start
        if (scrap) after = emptyList()
        // Past the hole English hears the next Persian word and makes something of it: that is not the phrase.
        val phrase = if (after.isEmpty()) english else english.filter { it.start < next - 0.02 }
        if (phrase.size < if (lone) 1 else LEAST) return l
        return before + (if (after.isEmpty()) phrase else phrase.dropLast(1) + phrase.last().let { it.copy(text = it.text.trimEnd('.')) }) + after
    }
}
