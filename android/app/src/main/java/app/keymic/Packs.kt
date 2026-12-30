package app.keymic

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/**
 * The speech packs: the one inside the app, and those the user downloads. This file holds the app's only connection, and
 * it only ever GETs a pack the user asked for, from one pinned address, and opens it only when its sha256 is right.
 */
object Packs {
    class Pack(val id: String, val size: Long, val sha: String, val langs: List<String>)
    /** The app comes with English and nothing else switched on. Its pack also knows these two, which cost no download but are added by hand like the rest. */
    const val BUILT_IN = "en-ru-uk"
    private const val LIST = "packs.json"

    private var base = ""
    private var list: List<Pack> = emptyList()
    fun all(ctx: Context): List<Pack> {
        if (list.isEmpty()) synchronized(this) {
            val j = JSONObject(ctx.assets.open(LIST).use { it.readBytes().decodeToString() }); base = j.getString("base"); val a = j.getJSONArray("packs")
            list = List(a.length()) { i -> a.getJSONObject(i).let { p -> Pack(p.getString("id"), p.getLong("size"), p.getString("sha256"), p.getJSONArray("langs").let { l -> List(l.length()) { l.getString(it) } }) } }
            // Before 2.0 English and Persian lived inside the app: whoever has that pack keeps it, with no download.
            ctx.noBackupFilesDir.listFiles()?.firstOrNull { it.name.startsWith("en-fa.tzf.") && !it.name.endsWith(".part") }?.let { if (file(ctx, "en-fa").exists()) it.delete() else it.renameTo(file(ctx, "en-fa")) }
        }
        return list
    }
    fun of(ctx: Context, id: String) = all(ctx).firstOrNull { it.id == id }

    private fun dir(ctx: Context) = File(ctx.noBackupFilesDir, "packs").apply { mkdirs() }
    fun file(ctx: Context, id: String) = File(dir(ctx), "$id.tzf")
    fun has(ctx: Context, p: Pack) = p.id == BUILT_IN || file(ctx, p.id).length() > 0
    fun installed(ctx: Context) = all(ctx).filter { has(ctx, it) }
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("keymic", Context.MODE_PRIVATE)
    val extra = listOf("ru", "uk")
    fun added(ctx: Context) = prefs(ctx).getBoolean("extra", false)
    fun add(ctx: Context, yes: Boolean) { prefs(ctx).edit().putBoolean("extra", yes).apply(); if (!yes && choice(ctx).substringAfter(':') in extra) choose(ctx, "auto") }
    /** The languages of [p] that are on this phone. */
    fun langs(ctx: Context, p: Pack) = if (p.id == BUILT_IN && !added(ctx)) p.langs - extra.toSet() else p.langs
    fun delete(ctx: Context, p: Pack) { file(ctx, p.id).delete(); if (choice(ctx).startsWith(p.id + ":")) choose(ctx, "auto") }

    // ---- which language ---------------------------------------------------------------------------------------------

    /** «auto», or «pack:language». */
    fun choice(ctx: Context): String {
        all(ctx); val prefs = prefs(ctx)
        prefs.getString("voice", null)?.let { v -> if (v == "auto" || of(ctx, v.substringBefore(':'))?.let { has(ctx, it) } == true) return v }
        // Whoever had KeyMic before 2.0 has two languages: it goes on in Persian and changes to English when the user does. A new phone starts in English.
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val old = prefs.getString("speech", null) ?: if (prefs.contains("dock2") || info.firstInstallTime != info.lastUpdateTime) "fa" else "en"
        val v = if (old == "fa" && file(ctx, "en-fa").length() > 0) "auto".also { spoke(ctx, "fa") } else "$BUILT_IN:en"
        choose(ctx, v); return v
    }
    fun choose(ctx: Context, v: String) { prefs(ctx).edit().putString("voice", v).apply(); if (v != "auto") spoke(ctx, v.substringAfter(':')) }

    /** «auto» writes in the language spoken last until it hears another one. */
    fun lastSpoken(ctx: Context) = prefs(ctx).getString("tongue", null) ?: "en"
    fun spoke(ctx: Context, lang: String) = prefs(ctx).edit().putString("tongue", lang).apply()

    /** Among the packs on the phone, the one to hear [lang] with: one that also knows English first, then the most special one. */
    fun bestFor(ctx: Context, lang: String) = installed(ctx).filter { lang in langs(ctx, it) }.minByOrNull { if (it.id == BUILT_IN) 0 else (if ("en" in it.langs) 0 else 100) + it.langs.size }

    private val own = mapOf("sr_latn" to "Srpski (latinica)", "sr" to "Српски (ћирилица)", "no-Bokmål" to "Norsk bokmål", "no-Nynorsk" to "Norsk nynorsk", "ku-Kurmanji" to "Kurdî (Kurmancî)", "ku-Sorani" to "کوردی (سۆرانی)",
        "ar-Levantine" to "العربية (الشامية)", "ar-Gulf" to "العربية (الخليجية)", "uz-Latn" to "Oʻzbekcha (lotin)", "uz-Cyrl" to "Ўзбекча (кирилл)", "uz-Latin-Russian" to "Oʻzbekcha + русский", "hi-Deva" to "हिन्दी (केवल देवनागरी)",
        "mr-Deva" to "मराठी (केवळ देवनागरी)", "ja-Hira" to "日本語 (ひらがな)", "ja-Kana" to "日本語 (カタカナ)", "ja" to "日本語", "zh-Hans" to "中文 (简体)", "zh-Hant" to "中文 (繁體)", "yue" to "粵語", "fa" to "فارسی", "ba" to "Башҡортса", "tt" to "Татарча")
    /** A language in its own name, and in the reader's. */
    fun name(code: String): String = own[code] ?: Locale.forLanguageTag(code).let { it.getDisplayName(it) }.replaceFirstChar { it.titlecase(Locale.ROOT) }
    fun nameFor(code: String, reader: Locale): String = Locale.forLanguageTag(when { code.startsWith("no-B") -> "nb"; code.startsWith("no-N") -> "nn"; else -> code.replace('_', '-').substringBefore('-') }).getDisplayLanguage(reader)

    // ---- fetching ---------------------------------------------------------------------------------------------------

    private val one = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    /** 0..1 while a pack waits or comes; absent otherwise. */
    val coming = java.util.concurrent.ConcurrentHashMap<String, Float>()
    @Volatile var onChange: ((failed: String?) -> Unit)? = null
    private fun tell(failed: String? = null) { main.post { onChange?.invoke(failed) } }

    fun fetch(ctx: Context, p: Pack) {
        val app = ctx.applicationContext
        if (has(app, p) || coming.putIfAbsent(p.id, 0f) != null) return
        tell()
        one.execute { var bad: String? = null; try { if (coming.containsKey(p.id)) get(app, p) } catch (e: Exception) { Log.e("KeyMic", "pack ${p.id}", e); bad = p.id }; coming.remove(p.id); tell(bad) }
    }
    fun cancel(p: Pack) { coming.remove(p.id); tell() }

    private fun get(ctx: Context, p: Pack) {
        val part = File(dir(ctx), "${p.id}.part")
        if (dir(ctx).usableSpace < p.size * 3) throw java.io.IOException("no room")
        for (turn in 1..4) {
            if (part.length() >= p.size) break
            try {
                val c = URL(base + p.id + ".tzf.gz").openConnection() as HttpURLConnection
                c.connectTimeout = 20_000; c.readTimeout = 30_000
                if (part.length() > 0) c.setRequestProperty("Range", "bytes=${part.length()}-")      // goes on where it broke off
                val more = c.responseCode == 206
                if (c.responseCode !in 200..206) throw java.io.IOException("answer ${c.responseCode}")
                var at = if (more) part.length() else 0L; var shown = 0L
                c.inputStream.use { i -> FileOutputStream(part, more).use { o ->
                    val b = ByteArray(1 shl 16)
                    while (true) {
                        val n = i.read(b); if (n < 0) break
                        o.write(b, 0, n); at += n
                        if (coming.replace(p.id, at / p.size.toFloat()) == null) return                  // cancelled: what came is kept for the next time
                        if (at - shown > 400_000) { shown = at; tell() }
                    }
                } }
            } catch (e: java.io.IOException) { if (turn == 4) throw e; Log.i("KeyMic", "pack ${p.id} again: $e"); Thread.sleep(1500L * turn) }
        }
        val d = MessageDigest.getInstance("SHA-256")
        part.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
        if (d.digest().joinToString("") { "%02x".format(it) } != p.sha) { part.delete(); throw java.io.IOException("not the published file") }
        val tmp = File(dir(ctx), "${p.id}.tmp")
        GZIPInputStream(part.inputStream(), 1 shl 16).use { i -> tmp.outputStream().use { i.copyTo(it, 1 shl 16) } }
        check(tmp.renameTo(file(ctx, p.id))) { "rename" }; part.delete()
        Log.i("KeyMic", "pack ${p.id} is here")
    }
}
