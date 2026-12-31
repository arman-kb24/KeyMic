package app.keymic

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread
import kotlin.math.log10

/** The native calls of cpp/keymic.c. */
object Asr {
    init { System.loadLibrary("keymic") }
    external fun load(asr: String, vad: String): Long
    external fun lastError(): ByteArray?
    external fun open(models: Long, lang: String): Long
    external fun push(session: Long, pcm: FloatArray, n: Int): ByteArray?
    external fun finish(session: Long): ByteArray?
    external fun close(session: Long)
    external fun unload(models: Long)
    external fun lidLoad(lid: String, vad: String): Long
    /** Which of [among] is spoken; null while there is less than [least] seconds of speech. Answers «code percent». */
    external fun lidDetect(lid: Long, pcm: FloatArray, n: Int, among: String, least: Float): ByteArray?
    /** [lean]: how far this one hearing leans from [lang] toward the pack's first language, 0..1. */
    external fun sure(models: Long, lang: String, pcm: FloatArray, n: Int): ByteArray?
    external fun hear(models: Long, lang: String, lean: Float, pcm: FloatArray, n: Int): ByteArray?
}

/**
 * Microphone to text, all on the phone. The microphone opens the instant the key is tapped and the sound waits in a queue while
 * the model loads, so the first word is never lost. The model leaves the memory two minutes after the last use.
 */
object Ear {
    private const val RATE = 16000
    private const val STEP = 1600                       // 100 ms
    private const val LEAD = 4800                       // silence put before a short stretch that is heard again
    private const val QUIET_MS = 20_000L                // nobody speaks for this long: the mic closes by itself
    private const val KEEP_MS = 120_000L
    private val hand = Handler(HandlerThread("asr").apply { start() }.looper)
    private var models = 0L
    /** The sound since the last finished sentence, and the English phrases put into it. */
    private class Tape(private val hold: Int = 28) {
        var pcm = FloatArray(0); var from = 0.0
        fun add(x: FloatArray) { pcm += x; val most = hold * RATE; if (pcm.size > most) { val k = pcm.size - most; pcm = pcm.copyOfRange(k, pcm.size); from += k / RATE.toDouble() } }
        val now get() = from + pcm.size / RATE.toDouble()
        fun last(s: Double) = pcm.copyOfRange(maxOf(0, pcm.size - (s * RATE).toInt()), pcm.size)
        fun keep(to: Double) { pcm = pcm.copyOf(((to - from) * RATE).toInt().coerceIn(0, pcm.size)) }
        fun cut(to: Double) { val k = ((to - from) * RATE).toInt().coerceIn(0, pcm.size); pcm = pcm.copyOfRange(k, pcm.size); from += k / RATE.toDouble() }
    }
    private fun hear(lang: String, lean: Float, pcm: FloatArray, from: Double): List<Mixer.W> {
        val said = ArrayList<Mixer.W>(); val l = JSONArray(Asr.hear(models, lang, lean, pcm, pcm.size)?.decodeToString() ?: "[]")
        for (i in 0 until l.length()) Mixer.words(l.getJSONArray(i)).mapTo(said) { it.copy(start = it.start + from, end = it.end + from) }
        return said
    }

    private var swap: Swap? = null                      // only while Persian is written
    private var lists: Swap? = null
    /** The English words of a finished sentence in English letters. A slow phone stops asking after a second and a half. */
    private fun letters(tape: Tape, first: List<Mixer.W>, to: Double): List<Mixer.W> {
        val s = swap ?: return first; val n = ((to - tape.from) * RATE).toInt().coerceIn(0, tape.pcm.size)
        if (first.isEmpty() || n < RATE / 2) return first
        val t = System.currentTimeMillis(); val pcm = tape.pcm.copyOf(n); val ears = ArrayList<Pair<List<Mixer.W>, Boolean>>()
        for (e in Swap.EARS) { if (System.currentTimeMillis() - t > 1500) break; ears.add((if (e == null) hear("en", 0f, pcm, tape.from) else hear("fa", e, pcm, tape.from)) to (e == null)) }
        val out = s.words(first, ears)
        Log.i("KeyMic", "${ears.size} ears on ${n * 10 / RATE / 10f} s took ${System.currentTimeMillis() - t} ms, ${out.indices.count { out[it].text != first[it].text }} words in English letters")
        return out
    }

    private fun ask(lang: String, x: FloatArray) = Asr.sure(models, lang, x, x.size)!!.decodeToString().split(" ").let { Tongue.Heard(lang, it[0].toInt(), it[1].toInt()) }
    /** A short stretch with a room's quiet around it: 0.3 s before and 0.5 s after. Measured on single words, bare ones came out blank and these did not. */
    private fun framed(x: FloatArray) = FloatArray(LEAD + x.size + RATE / 2) { i -> if (i in LEAD until LEAD + x.size) x[i - LEAD] else ((i * 7919L % 13) - 6) / 6f * 2e-4f }
    /** One English word alone in a hole: only a known word that English is sure of and Persian hears nothing in. */
    private fun loneWord(x: FloatArray, w: Mixer.W): Boolean {
        if (swap?.knows(w.text) != true) return false
        val e = ask("en", x); return e.pieces > 0 && e.sure > -100 && ask("fa", x).pieces == 0
    }

    private fun english(tape: Tape, first: List<Mixer.W>, to: Double): List<Mixer.W> {
        var out = first
        for (h in Mixer.holes(first, tape.from, minOf(to, tape.now))) {
            val a = ((h.from - tape.from) * RATE).toInt().coerceIn(0, tape.pcm.size); val b = ((h.to - tape.from) * RATE).toInt().coerceIn(a, tape.pcm.size)
            val t = System.currentTimeMillis(); var x = tape.pcm.copyOfRange(a, b); var said = hear("en", 0f, x, h.from)
            // Cut out bare, a short word often comes out blank («workshop»); with a little silence around it the model writes it.
            if (said.isEmpty() && x.size > RATE * 0.3) { x = framed(x); said = hear("en", 0f, x, h.from - LEAD / RATE.toDouble()) }
            // English mode makes «I got it» of mumbled Persian too, so the detector must also call it English.
            val lone = said.size == 1 && loneWord(x, said[0])
            val sure = lone || said.size < 2 || Asr.lidDetect(lid, tape.pcm.copyOfRange(a, b), b - a, "en,fa", 0.2f)?.decodeToString()?.startsWith("en") != false
            if (sure) out = Mixer.fill(out, h, said, lone)
            Log.i("KeyMic", "a hole of ${(b - a) * 10 / RATE / 10f} s heard in ${System.currentTimeMillis() - t} ms: ${said.size} English words${if (sure) "" else ", but it is Persian"}")
        }
        return out
    }
    /** The engine's events with the English phrases put into its finished sentences. */
    private fun enrich(json: String, tape: Tape, last: Boolean): String {
        val a = JSONArray(json); var over = false; var open: List<Mixer.W> = emptyList(); var at = -1
        for (i in 0 until a.length()) { val e = a.getJSONObject(i)
            when (e.optString("type")) { "commit" -> at = i; "partial" -> open = Mixer.words(e.optJSONArray("open")); "eou" -> over = e.optDouble("p") > 0.5 } }
        if (at < 0 && !last && !(over && open.isEmpty())) return json
        // Every finished sentence is heard by itself, up to where the next one begins: in one long stretch the phrases drown.
        val commits = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("type") == "commit" }.map { Mixer.words(it.optJSONArray("words")) }.filter { it.isNotEmpty() }
        val end = if (last || open.isEmpty()) tape.now else open.first().start - 0.05
        val out = JSONArray(); var changed = false
        for (k in 0 until maxOf(1, commits.size)) {
            val words = commits.getOrElse(k) { emptyList() }
            val to = if (k + 1 < commits.size) commits[k + 1].first().start - 0.05 else end
            val mixed = english(tape, letters(tape, words, to), to)
            if (mixed.isNotEmpty()) { tape.cut(to); out.put(JSONObject().put("type", "commit").put("words", Mixer.json(mixed))) }
            if (mixed != words) changed = true
        }
        if (!changed) return json
        for (i in 0 until a.length()) if (a.getJSONObject(i).optString("type") == "partial") out.put(a.getJSONObject(i))
        return out.toString()
    }
    private val end = FloatArray(0)

    interface Listener {
        fun onText(json: String)                        // on the asr thread
        fun onTongue(at: Double)                        // on the asr thread: another language begins there, and the times start again at 0
        fun onLevel(level: Float)                       // 0..1, on the recorder thread
        fun onEnd(why: String)                          // on the asr thread, after the last text
    }

    private class Run(val listener: Listener) {
        val queue = LinkedBlockingQueue<FloatArray>()
        val copy = LinkedBlockingQueue<FloatArray>()    // the same sound for the language detector
        val changes = ConcurrentLinkedQueue<Change>()
        /** How far the recogniser has come, and where its last word ends, in seconds since the start. */
        @Volatile var read = 0.0; @Volatile var wrote = 0.0
        /** The language being written now. */
        @Volatile var lang = ""
        @Volatile var stop = ""
        @Volatile var heardAt = System.currentTimeMillis()
    }

    @Volatile private var run: Run? = null
    /** False from the moment of the tap that stops it, though the last words are still being written: a new tap then starts at once. */
    val listening get() = run?.stop?.isEmpty() == true

    fun stop(why: String) { run?.let { if (it.stop.isEmpty()) it.stop = why } }

    fun start(ctx: Context, choice: String, listener: Listener) {
        if (listening) return
        val r = Run(listener); run = r
        hand.removeCallbacksAndMessages("unload")
        val app = ctx.applicationContext
        thread(name = "mic") { record(app, r) }
        hand.post { recognise(app, r, choice) }
    }

    private fun words(ctx: Context) = GZIPInputStream(ctx.assets.open("words.gz.bin")).use { it.readBytes().decodeToString() }.split("\n\n").let { Swap(it[0].lines().toHashSet(), it[1].lines().toHashSet(), it[1].lines().take(6000).toHashSet(), it.getOrElse(2) { "" }.lines().filter { '\t' in it }.associate { l -> l.substringBefore('\t') to l.substringAfter('\t') }).rank(it[0].lines() to it[1].lines()) }

    /** Unpack the model once, ahead of the first tap. */
    fun prepare(ctx: Context) { val app = ctx.applicationContext; hand.post { try { Packs.all(app); file(app, "${Packs.BUILT_IN}.tzf"); file(app, "silero_vad.onnx"); file(app, "tinylid.bin") } catch (e: Exception) { Log.e("KeyMic", "unpack", e) } } }

    private fun file(ctx: Context, name: String): File {
        val f = File(ctx.noBackupFilesDir, "$name.${BuildConfig.MODEL}")
        if (f.length() > 0) return f
        val tmp = File(f.path + ".part")
        ctx.assets.open("$name.bin").use { raw -> GZIPInputStream(raw, 1 shl 16).use { i -> tmp.outputStream().use { i.copyTo(it, 1 shl 16) } } }
        check(tmp.renameTo(f)) { "rename $name" }
        ctx.noBackupFilesDir.listFiles()?.forEach { if (it.name.startsWith(name) && it != f) it.delete() }
        return f
    }

    private var pack = ""                              // whose model is in the memory
    private var lid = 0L
    private fun open(ctx: Context, id: String) {
        if (models != 0L && pack == id) return
        if (models != 0L) { Asr.unload(models); models = 0L }
        val t = System.currentTimeMillis(); val f = if (id == Packs.BUILT_IN) file(ctx, "$id.tzf") else Packs.file(ctx, id)
        models = Asr.load(f.path, file(ctx, "silero_vad.onnx").path); pack = id
        Log.i("KeyMic", "pack $id loaded in ${System.currentTimeMillis() - t} ms")
    }

    private const val SOON = 0.9                         // s of voice without a new word after which another language is tried
    private const val HOLD = 12                          // s of sound the detector keeps to find the place of a change
    /** Another language begins [at] seconds after the start of the talk. */
    private class Change(val at: Double, val lang: String)

    /** The language detector hears its own copy of the sound on its own thread, so a recogniser that lags on a slow phone never makes it late. */
    private val nose = Executors.newSingleThreadExecutor()
    @Synchronized private fun nosed(ctx: Context) { if (lid == 0L) lid = Asr.lidLoad(file(ctx, "tinylid.bin").path, file(ctx, "silero_vad.onnx").path) }
    private fun smell(ctx: Context, r: Run, first: String, among: String) = nose.submit {
        try {
            nosed(ctx); var t = Tongue(first); val tape = Tape(HOLD); var asked = 0.0; var since = 0.0
            fun ask(least: Float, over: Boolean) {
                asked = tape.now; val said = ArrayList<Tongue.Said>()
                for (w in doubleArrayOf(2.0, 3.0)) {
                    if (said.any { it.code == t.lang && it.percent >= Tongue.SURE }) break       // the same language, surely: no second look
                    val y = tape.last(minOf(w, tape.now - since))
                    Asr.lidDetect(lid, y, y.size, among, least)?.decodeToString()?.let { said.add(Tongue.Said(it.substringBefore(' '), it.substringAfter(' ').toInt(), w)) }
                }
                val mute = over || tape.now - r.read < 1 && r.read - maxOf(r.wrote, since) > 1.6
                t.hear(said, tape.now, mute)?.let { code ->
                    val old = t.lang
                    fun sound(a: Double, b: Double, want: String): Int {
                        val y = tape.pcm.copyOfRange(((a - tape.from) * RATE).toInt().coerceIn(0, tape.pcm.size), ((b - tape.from) * RATE).toInt().coerceIn(0, tape.pcm.size))
                        val v = (if (y.size < RATE / 3) null else Asr.lidDetect(lid, y, y.size, "$old,$code", 0.2f)?.decodeToString()) ?: return 20
                        return v.substringAfter(' ').toInt().let { if (v.substringBefore(' ') == want) it else -it }
                    }
                    val end = tape.now; val begin = since
                    since = t.cut(tape.pcm, tape.from, since) { c -> (if (c - begin < 0.35) 20 else sound(maxOf(begin, c - 2.5), c, old)) + sound(c, minOf(end, c + 3), code) }
                     r.changes.add(Change(since, code)); t = Tongue(code)
                    Log.i("KeyMic", "$code since ${"%.1f".format(since)}, sure at ${"%.1f".format(tape.now)}")
                }
            }
            while (true) {
                val x = r.copy.take(); if (x === end) break
                if (r.lang.isNotEmpty() && r.lang != t.lang && r.changes.isEmpty()) { t = Tongue(r.lang); since = maxOf(since, tape.now - 0.5) }     // the recogniser found out by itself
                tape.add(x); if (tape.now - asked >= 0.5) ask(1f, false)
            }
            if (tape.now - asked > 0.05) ask(0.4f, true)                 // a last short sentence may be over before the change was sure
        } catch (e: Throwable) { Log.e("KeyMic", "smell", e) }
    }

    /** Hears the pauses by loudness, block by block: true at the moment 0.3 s of quiet follow at least 0.2 s of voice. */
    private class Rests {
        private var floor = -30.0; private var voice = 0; private var quiet = 0
        /** Seconds of voice heard since [heard] was called last. */
        var loud = 0.0; private set
        fun heard() { loud = 0.0 }
        fun hear(x: FloatArray): Boolean {
            var e = 0.0; for (v in x) e += v * v
            val db = 10 * log10(e / x.size + 1e-9); floor = if (db < floor) maxOf(db, -70.0) else floor + 0.05
            if (db > maxOf(floor + 12, -55.0)) { voice++; quiet = 0; loud += x.size / RATE.toDouble(); return false }
            if (++quiet != 3 || voice < 2) return false
            voice = 0; return true
        }
    }

    /** Without the quiet before the first word: after two seconds of it the model writes nothing at all. */
    private fun voiced(x: FloatArray, lead: Int): FloatArray {
        val n = x.size / STEP; if (n < 4) return x
        val e = DoubleArray(n) { i -> var a = 0.0; for (k in i * STEP until (i + 1) * STEP) a += x[k] * x[k]; a }
        val first = e.indexOfFirst { v -> v > e.max() * 0.02 }
        return x.copyOfRange(maxOf(0, first - lead) * STEP, x.size)
    }

    /** One recognition in one language. Its times count from its own first sound. */
    private class Part(val pack: String, val lang: String, val two: Boolean, val session: Long, val base: Double) {
        val tape = Tape(); var last = ""
        var pause = false; var mark = 0.0                               // the speaker paused; what came before [mark] is judged
        var open: List<Mixer.W> = emptyList(); var done = 0.0           // the words that may still change, and where the finished ones end
    }

    private fun recognise(ctx: Context, r: Run, choice: String) {
        var p: Part? = null
        val auto = choice == "auto"; val among = Packs.installed(ctx).flatMap { Packs.langs(ctx, it) }.distinct()
        /** In automatic mode the pack that knows most of the user's languages: a change inside one pack loads nothing, and both languages can be asked. */
        fun packFor(code: String): String { val l = Packs.installed(ctx).filter { code in Packs.langs(ctx, it) }; val n = { x: Packs.Pack -> Packs.langs(ctx, x).count { it in among } }
            val most = l.maxOf(n); return Packs.bestFor(ctx, code)!!.takeIf { n(it) == most }?.id ?: l.first { n(it) == most }.id }
        fun begin(id: String, code: String, base: Double): Part {
            open(ctx, id); val two = code != "en" && Packs.of(ctx, id)?.langs?.contains("en") == true
            if (two) nosed(ctx)
            swap = if (code == "fa" && two) lists ?: words(ctx).also { lists = it } else null
            val s = if (models != 0L) Asr.open(models, code) else 0L
            if (s == 0L) { Log.e("KeyMic", "asr: " + Asr.lastError()?.decodeToString()); r.stop = "engine" }
            r.lang = code
            return Part(id, code, two, s, base)
        }
        // The engine repeats an unchanged sentence while it is quiet: only news is typed, and only news keeps the mic open.
        fun news(p: Part, b: ByteArray?, end: Boolean = false) {
            val j = b?.decodeToString() ?: return
            if ("\"eou\"" in j) p.pause = true
            if (j.length > 2 && j != p.last || end && p.two) {
                p.last = j; val k = if (p.two) enrich(j, p.tape, end) else j
                val a = JSONArray(k)
                for (i in 0 until a.length()) { val e = a.getJSONObject(i); when (e.optString("type")) {
                    "commit" -> { p.open = emptyList(); Mixer.words(e.optJSONArray("words")).lastOrNull()?.let { p.done = maxOf(p.done, it.end) } }
                    "partial" -> p.open = Mixer.words(e.optJSONArray("open")) + Mixer.words(e.optJSONArray("tail"))
                } }
                r.wrote = p.base + maxOf(p.done, p.open.lastOrNull()?.end ?: 0.0)
                if (k.length > 2) { r.heardAt = System.currentTimeMillis(); r.listener.onText(k) }
            }
        }
        fun heard(b: ByteArray?): Int { val a = JSONArray(b?.decodeToString() ?: "[]"); return (0 until a.length()).sumOf { i -> val e = a.getJSONObject(i); listOf("words", "open", "tail").sumOf { e.optJSONArray(it)?.length() ?: 0 } } }
        /** Ends [o] where the other language began, and hears everything after that again in [code]. */
        fun turn(o: Part, c: Change, asked: Boolean = false): Part {      // [asked]: the recogniser itself was asked and found the old words wrong
            val code = c.lang; val least = maxOf(o.done, o.tape.from); val said = c.at - o.base
            // Where the old language wrote nothing before the change, the new one hears that too: a first «Hey» was lost there.
            var at = (if (o.open.none { it.start < said - 0.05 }) maxOf(least, minOf(said, o.tape.now) - 6) else maxOf(said, least)).coerceAtMost(o.tape.now)
            // The place of the change is a guess. Good words behind it are kept, and the other language starts after them.
            val behind = o.open.filter { it.start >= at - 0.05 }
            if (behind.size > 1 && models != 0L && Packs.of(ctx, o.pack)?.langs?.contains(code) == true) {
                val end = behind.last().end + 0.1; val x = o.tape.pcm.copyOfRange(((at - o.tape.from) * RATE).toInt().coerceIn(0, o.tape.pcm.size), ((end - o.tape.from) * RATE).toInt().coerceIn(0, o.tape.pcm.size))
                if (x.size > RATE * 0.3 && !Tongue.whole(behind.size, ask(o.lang, x), ask(code, x))) { at = end.coerceAtMost(o.tape.now); Log.i("KeyMic", "${behind.size} good words stay") }
            }
            // A word that stays and still sounds at that place would be heard and written a second time.
            o.open.lastOrNull { it.start < at - 0.05 }?.let { at = maxOf(at, minOf(it.end, at + 0.6)).coerceAtMost(o.tape.now) }
            val rest = Tape().also { it.pcm = o.tape.pcm; it.from = o.tape.from; it.cut(at) }.pcm
            val kept = o.open.filter { it.start < at - 0.05 }
            Log.i("KeyMic", "from ${o.lang} to $code: heard ${"%.1f".format(o.tape.now)} s, it began at ${"%.1f".format(at)}, ${kept.size} of ${o.open.size} open words stay")
            fun commit(l: List<Mixer.W>) = JSONArray().put(JSONObject().put("type", "commit").put("words", Mixer.json(l))).toString()
            val lost = o.open.size - kept.size; var stay: String? = null
            if (o.tape.now - at < 0.3 && o.session != 0L) news(o, Asr.finish(o.session), true)      // nothing after the change was read: the engine ends its last word itself
            else { stay = commit(o.open); o.tape.keep(at) }
            val json = if (stay == null) null else if (o.two && kept.isNotEmpty()) enrich(commit(kept), o.tape, true) else commit(kept)
            Asr.close(o.session); p = null
            var n = begin(if (Packs.of(ctx, o.pack)?.langs?.contains(code) == true) o.pack else packFor(code), code, o.base + at); p = n
            Packs.spoke(ctx, code)
            val again = if (n.session != 0L && rest.isNotEmpty()) { n.tape.add(rest); Asr.push(n.session, rest, rest.size) } else null
            // The old words go only when the new language heard something in their place. Noise once passed for another language and took them away.
            if (json != null && lost > 0 && (heard(again) == 0 || !asked && heard(again) * 2 < lost)) {
                Log.i("KeyMic", "$code wrote ${heard(again)} words for $lost: the old ones stay")
                r.listener.onText(stay!!); r.listener.onTongue(at + rest.size / RATE.toDouble())
                if (n.session != 0L) Asr.close(n.session)
                n = begin(n.pack, code, o.base + at + rest.size / RATE.toDouble()); p = n
                return n
            }
            if (json != null) r.listener.onText(json)
            r.listener.onTongue(at)
            news(n, again)
            return n
        }
        /** At a pause: was the stretch since the last one really in this language? If not, it is heard again in the right one. */
        fun judge(o: Part, early: Boolean = false): Part {
            if (!early) o.pause = false
            val from = maxOf(o.mark, o.tape.from, o.tape.now - 9, if (early) maxOf(o.done, o.open.lastOrNull()?.end ?: 0.0) else 0.0); val y = o.tape.last(o.tape.now - from); var x = framed(voiced(y, 0)); if (!early && o.tape.now - from > 0.6) o.mark = o.tape.now
            val others = (Packs.of(ctx, o.pack)?.let { Packs.langs(ctx, it) } ?: emptyList()).filter { it != o.lang && it in among }
            if (others.isEmpty() || x.size - LEAD - RATE / 2 < RATE * 0.3) return o
            val t = System.currentTimeMillis()
            val all = arrayListOf(ask(o.lang, x)); if (!Tongue.plain(all[0])) others.mapTo(all) { ask(it, x) }
            // A short word can come out blank with one length of silence before it and not with another: one more try.
            if (!early && all.none { it.pieces > 0 }) { x = voiced(y, 5); all.clear(); all.add(ask(o.lang, x)); others.mapTo(all) { ask(it, x) } }
            var code = Tongue.judge(all, o.lang).let { c -> if (early && all.none { it.code == c && it.pieces >= 2 }) o.lang else c }
            Log.i("KeyMic", "${if (early) "silent" else "pause"} at ${"%.1f".format(o.base + o.tape.now)}: ${all.joinToString { "${it.code} ${it.sure} (${it.pieces})" }} in ${System.currentTimeMillis() - t} ms")
            // One short word that both languages claim: how common it is in each of them decides.
            val two = all.filter { it.pieces in 1..5 }
            if (!early && all.size == 2 && two.size == 2 && x.size < RATE * 2.3 && all.map { it.code }.toSet() == setOf("en", "fa")) {
                val w = (lists ?: words(ctx).also { lists = it }); val said = all.map { hear(it.code, 0f, x, 0.0) }
                if (said.all { it.size == 1 }) Tongue.common(all[0].code, w.rankOf(all[0].code, said[0][0].text), all[1].code, w.rankOf(all[1].code, said[1][0].text))?.let { code = it; Log.i("KeyMic", "one word for both: $it") }
            }
            if (code == o.lang) return o
            // Someone who speaks Persian for a while and ends in English must keep the Persian. The whole stretch once turned into English there.
            val stand = o.open.filter { it.start >= from - 0.05 }
            if (!early && !Tongue.whole(stand.size, all[0], all.first { it.code == code })) return judge(o, true)
            return turn(o, Change(o.base + from, code), true).also { it.mark = it.tape.now }
        }
        try {
            val first = if (auto) Packs.lastSpoken(ctx).let { l -> if (l in among) l else among.first() } else choice.substringAfter(':')
            val job = if (auto && among.size > 1) smell(ctx, r, first, among.joinToString(",")) else null
            var o = begin(if (auto) packFor(first) else choice.substringBefore(':'), first, 0.0); p = o
            fun turns() { while (o.session != 0L) { val c = r.changes.peek() ?: break; if (c.at > o.base + o.tape.now) break; r.changes.poll(); if (c.lang != o.lang) o = turn(o, c) } }
            val rests = Rests(); var wrote = 0.0
            while (o.session != 0L) {
                var pcm = r.queue.take()
                if (pcm === end) break
                // Behind the voice (a slow phone, or the model was loading): take what waits in one push, but only up to the next pause.
                var still = rests.hear(pcm)
                if (r.queue.size > 3 && !still) {
                    val more = ArrayList<FloatArray>(); more.add(pcm)
                    while (!still) { val n = r.queue.peek() ?: break; if (n === end) break; more.add(r.queue.poll()!!); still = rests.hear(n) }
                    val all = FloatArray(more.sumOf { it.size }); var at = 0
                    for (x in more) { x.copyInto(all, at); at += x.size }
                    pcm = all
                }
                // A lagging recogniser already knows where the next language begins, and never reads past that in the old one.
                while (job != null && o.session != 0L) {
                    val c = r.changes.peek() ?: break; val k = ((c.at - o.base - o.tape.now) * RATE).toInt(); if (k >= pcm.size) break
                    if (k > 0) { val x = pcm.copyOf(k); pcm = pcm.copyOfRange(k, pcm.size); o.tape.add(x); news(o, Asr.push(o.session, x, k)) }
                    r.changes.poll(); if (c.lang != o.lang) o = turn(o, c)
                }
                if (o.session == 0L) break
                if (o.two || auto) o.tape.add(pcm)
                news(o, Asr.push(o.session, pcm, pcm.size))
                if (r.wrote > wrote) { wrote = r.wrote; rests.heard() }
                // A voice, and this language writes nothing: the next one is asked at once, not only at the pause. That is how English shows early.
                if (auto && o.session != 0L && (o.pause || still || rests.loud >= SOON)) { val was = o; o = judge(o, !o.pause && !still); rests.heard(); if (o !== was) wrote = 0.0 }
                r.read = o.base + o.tape.now
            }
            if (job != null) { job.get(); turns() }
            if (auto && o.session != 0L && o.tape.now - o.mark > 0.6) o = judge(o)
            if (o.session != 0L) news(o, Asr.finish(o.session), true)
        } catch (e: Throwable) { Log.e("KeyMic", "recognise", e); r.stop = "engine" }
        finally {
            p?.let { if (it.session != 0L) Asr.close(it.session) }
            if (r.stop.isEmpty()) r.stop = "end"
            if (run === r) run = null
            hand.postAtTime({ if (run == null && models != 0L) { Asr.unload(models); models = 0L } }, "unload", android.os.SystemClock.uptimeMillis() + KEEP_MS)
            r.listener.onEnd(r.stop)
        }
    }

    /** A file instead of the microphone, for the emulator test only (a debuggable build reads files/test.pcm, 16 kHz s16). */
    private fun testSound(ctx: Context): File? = if (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) File(ctx.filesDir, "test.pcm").takeIf { it.exists() } else null

    @SuppressLint("MissingPermission")
    private fun record(ctx: Context, r: Run) {
        var rec: AudioRecord? = null
        val fake = testSound(ctx)?.inputStream()
        try {
            val buf = ShortArray(STEP); val raw = ByteArray(STEP * 2)
            if (fake == null) {
                val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE))
                if (rec.state != AudioRecord.STATE_INITIALIZED) { r.stop = "mic"; return }
                rec.startRecording()
            }
            var zeros = 0; var broke = 0; var floor = -30.0
            while (r.stop.isEmpty()) {
                val n = if (fake != null) {
                    Thread.sleep(100); val b = fake.read(raw)
                    if (b <= 0) { buf.fill(0); STEP } else { for (i in 0 until b / 2) buf[i] = ((raw[2 * i + 1].toInt() shl 8) or (raw[2 * i].toInt() and 255)).toShort(); b / 2 }
                } else rec!!.read(buf, 0, STEP)
                if (n <= 0) {                               // another app took the microphone for a moment: take it back before giving up
                    if (++broke > 5) { r.stop = "mic"; break }
                    Log.i("KeyMic", "mic read $n, try $broke"); try { rec!!.stop() } catch (_: Exception) {}; rec!!.release(); Thread.sleep(150)
                    rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, RATE)
                    if (rec.state == AudioRecord.STATE_INITIALIZED) rec.startRecording()
                    continue
                }
                broke = 0
                val f = FloatArray(n); var sum = 0.0
                for (i in 0 until n) { f[i] = buf[i] / 32768f; sum += f[i] * f[i] }
                // Android hands pure zeros to an app it will not let listen: say so instead of staying silent.
                if (sum == 0.0 && fake == null) { if (++zeros == 15) { r.stop = "silenced"; break } } else zeros = 0
                r.queue.put(f); r.copy.put(f)
                val db = 10 * log10(sum / n + 1e-9)     // about -60 in a quiet room, -20 for close speech
                // A voice keeps the mic open also while the model finds no words in it.
                floor = if (db < floor) db else floor + 0.05
                if (db > floor + 14 && db > -50) r.heardAt = System.currentTimeMillis()
                r.listener.onLevel(((db + 52) / 32).toFloat().coerceIn(0f, 1f))
                if (System.currentTimeMillis() - r.heardAt > QUIET_MS) r.stop = "quiet"
            }
        } catch (e: Exception) { Log.e("KeyMic", "record", e); r.stop = "mic" }
        finally {
            try { rec?.stop() } catch (_: Exception) {}
            rec?.release(); fake?.close()
            r.queue.put(end); r.copy.put(end)
        }
    }
}
