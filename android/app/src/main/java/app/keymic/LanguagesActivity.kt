package app.keymic

import android.app.AlertDialog
import android.net.ConnectivityManager
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast

/** Which language the user speaks: automatic, one of those on the phone, or one more to download. */
class LanguagesActivity : Screen() {
    private lateinit var here: LinearLayout
    private lateinit var more: LinearLayout
    private lateinit var all: Row
    private lateinit var hold: View
    private lateinit var moreHead: View
    private val rows = HashMap<String, Row>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = column()
        col.addView(text(getString(R.string.speech), 28f, ink, bold = true))
        col.addView(head(R.string.guide), gap(20))
        col.addView(box().apply { setPadding(d(18), d(12), d(18), d(14)); for (g in listOf(R.string.guide_1, R.string.guide_2, R.string.guide_3)) addView(text(getString(g), 15f, ink), gap(4)) }, gap(8))
        col.addView(head(R.string.yours), gap(24))
        here = box(); col.addView(here, gap(8))
        hold = text(getString(R.string.hold), 14f, soft); col.addView(hold, gap(8))
        moreHead = head(R.string.more); col.addView(moreHead, gap(24))
        col.addView(text(getString(R.string.more_why), 14f, soft), gap(4))
        all = Row("", "") { everything() }
        col.addView(box().apply { addView(all.view) }, gap(10))
        more = box(); col.addView(more, gap(10))
        show(col); build()
    }
    override fun onStart() { super.onStart(); Packs.onChange = { failed -> if (failed != null) Toast.makeText(this, R.string.failed, Toast.LENGTH_LONG).show(); if (rows.keys != missing().map { it.id }.toSet()) build() else progress() }; build() }
    override fun onStop() { super.onStop(); Packs.onChange = null }

    private val reader get() = resources.configuration.locales[0]
    private fun missing() = Packs.all(this).filter { !Packs.has(this, it) }.sortedBy { Packs.nameFor(it.langs[0], reader) }
    private fun names(p: Packs.Pack) = p.langs.map { Packs.nameFor(it, reader) }.distinct().joinToString(if (reader.language == "fa") "، " else ", ")
    private fun size(n: Long) = Formatter.formatShortFileSize(this, n)

    private fun build() {
        here.removeAllViews(); more.removeAllViews(); rows.clear()
        val now = Packs.choice(this)
        fun pick(v: String) { Packs.choose(this, v); build() }
        here.addView(Row(getString(R.string.auto), getString(R.string.auto_why)) { pick("auto") }.also { it.chosen(now == "auto") }.view)
        // A language that several packs know stands here once, with the pack that hears it best.
        for (l in Packs.installed(this).flatMap { Packs.langs(this, it) }.distinct().sortedBy { Packs.nameFor(it, reader) }) {
            val p = Packs.bestFor(this, l) ?: continue; val v = "${p.id}:$l"; val own = Packs.name(l); val theirs = Packs.nameFor(l, reader)
            here.addView(line())
            here.addView(Row(own, if (theirs.equals(own, true)) "" else theirs) { pick(v) }.also { r ->
                r.chosen(now.substringAfter(':') == l)
                if (l in Packs.extra && p.id == Packs.BUILT_IN) r.view.setOnLongClickListener { Packs.add(this, false); build(); true }
                else if (p.id != Packs.BUILT_IN) r.view.setOnLongClickListener { remove(p); true }
            }.view)
        }
        hold.visibility = if (Packs.installed(this).size > 1 || Packs.added(this)) View.VISIBLE else View.GONE
        val m = missing()
        if (!Packs.added(this)) more.addView(Row(Packs.extra.joinToString(if (reader.language == "fa") "، " else ", ") { Packs.nameFor(it, reader) }, getString(R.string.inside)) { Packs.add(this, true); build() }.also { it.button(getString(R.string.add)) }.view)
        for (p in m) {
            if (more.childCount > 0) more.addView(line())
            val r = Row(names(p), size(p.size)) { if (Packs.coming.containsKey(p.id)) Packs.cancel(p) else ask(p.size) { Packs.fetch(this, p) } }
            rows[p.id] = r; more.addView(r.view)
        }
        more.visibility = if (m.isEmpty()) View.GONE else View.VISIBLE
        progress()
    }

    private fun progress() {
        val m = missing()
        for (p in m) rows[p.id]?.let { r ->
            val f = Packs.coming[p.id]
            if (f == null) { r.button(getString(R.string.download)); r.note.text = size(p.size) }
            else { r.plain(getString(R.string.cancel)); r.note.text = if (f == 0f) getString(R.string.waiting) else "${size((f * p.size).toLong())} / ${size(p.size)}" }
        }
        all.name.text = when { m.isEmpty() -> getString(R.string.all_here); Packs.coming.isNotEmpty() -> getString(R.string.stop_all); else -> getString(R.string.download_all, size(m.sumOf { it.size })) }
        all.plain(if (m.isEmpty()) "✓" else "")
    }

    private fun everything() {
        val m = missing()
        if (Packs.coming.isNotEmpty()) m.forEach { Packs.cancel(it) } else if (m.isNotEmpty()) ask(m.sumOf { it.size }) { m.forEach { Packs.fetch(this, it) } }
    }

    /** On paid data the user is asked first. */
    private fun ask(size: Long, go: () -> Unit) {
        if (!getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) { go(); return }
        AlertDialog.Builder(this).setMessage(getString(R.string.metered, size(size))).setPositiveButton(R.string.download) { _, _ -> go() }.setNegativeButton(R.string.cancel, null).show()
    }
    private fun remove(p: Packs.Pack) = AlertDialog.Builder(this).setMessage(names(p) + "\n" + size(p.size)).setPositiveButton(R.string.remove) { _, _ -> Packs.delete(this, p); build() }.setNegativeButton(R.string.cancel, null).show()
}
