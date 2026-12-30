package app.keymic

import org.json.JSONArray

/** One step of what to do in the field: take [erase] characters back from the cursor, then type [type]. */
data class Edit(val erase: Int, val type: String)

/**
 * TinyASR's events turned into edits. The open sentence keeps changing while the user speaks, so only the part that really
 * changed is erased and typed again; a committed sentence is never touched after that.
 * Pure logic, no Android in it: src/test/…/TranscriptTest.kt runs it without a phone.
 */
class Transcript(private var glue: Boolean) {
    /** What stands in the field right now and may still change. */
    var live = ""; private set
    private var typed = false          // anything typed since the start, so the next words need a space before them
    private var seen = 0.0             // where in the speech the last word on the screen ends
    private var word = ""; private var same = ""    // the last word on the screen; a later hearing may move it a little, and it is still that word
    private var from = 0.0             // words before this moment belong to the user by now: never typed again

    /** The open sentence is no longer where we typed it (the message was sent, or something was typed by hand): what stands there
     *  belongs to the user, and what is said from now on goes to the cursor at once, in the middle of the sentence too. It starts with a
     *  space only when the cursor stands right after a word ([after]). */
    fun letGo(after: Boolean) { if (live.isNotEmpty()) { live = ""; from = seen - 0.05; same = word }; typed = false; glue = after }

    /** Another language began [at] seconds in, and the times of its words start again from there. */
    fun restart(at: Double) { from = maxOf(0.0, from - at); seen = maxOf(0.0, seen - at); same = "" }

    fun edits(json: String): Edit {
        val a = try { JSONArray(json) } catch (_: Exception) { return Edit(0, "") }
        val before = live
        val done = StringBuilder()
        var open: String? = null
        for (i in 0 until a.length()) {
            val ev = a.getJSONObject(i)
            when (ev.optString("type")) {
                "commit" -> {
                    val t = words(ev.optJSONArray("words"))
                    open = ""
                    if (t.isNotEmpty()) { done.append(lead()).append(t); typed = true }
                }
                "partial" -> open = join(words(ev.optJSONArray("open")), ev.optJSONArray("tail"))
            }
        }
        val o = open ?: return Edit(0, "")
        val tail = if (o.isEmpty()) "" else lead() + o
        val want = done.toString() + tail
        live = tail
        val alike = before.commonPrefixWith(want).length
        return Edit(before.length - alike, want.substring(alike))
    }

    private fun lead() = if (typed || glue) " " else ""

    private fun join(open: String, tail: JSONArray?): String {
        val t = words(tail)
        val tight = tail != null && tail.length() > 0 && tail.getJSONObject(0).let { it.optBoolean("join") && it.optDouble("start", 0.0) >= from }
        return if (open.isEmpty()) t else if (t.isEmpty()) open else if (tight) open + t else "$open $t"
    }

    private fun words(a: JSONArray?): String {
        val b = StringBuilder()
        for (i in 0 until (a?.length() ?: 0)) {
            val w = a!!.getJSONObject(i)
            if (w.optDouble("start", 0.0) < from) continue
            val bare = w.optString("text").trim('،', '.', '؟', '!', ',', '?')
            if (same.isNotEmpty() && bare == same && w.optDouble("start", 0.0) < from + 0.5) continue
            word = bare
            seen = maxOf(seen, w.optDouble("end", 0.0))
            if (b.isNotEmpty() && !w.optBoolean("join")) b.append(' ')
            b.append(w.optString("text"))
        }
        return b.toString()
    }
}
