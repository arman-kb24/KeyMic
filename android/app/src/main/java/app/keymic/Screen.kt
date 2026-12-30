package app.keymic

import android.app.Activity
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** What both screens are made of: cards, rows and texts in the phone's own colours. */
abstract class Screen : Activity() {
    protected val dp get() = resources.displayMetrics.density
    protected val dark get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private fun c(light: Int, night: Int) = getColor(if (dark) night else light)
    protected val ground get() = c(android.R.color.system_neutral1_50, android.R.color.system_neutral1_900)
    protected val card get() = c(android.R.color.system_neutral1_0, android.R.color.system_neutral1_800)
    protected val ink get() = c(android.R.color.system_neutral1_900, android.R.color.system_neutral1_50)
    protected val soft get() = c(android.R.color.system_neutral2_600, android.R.color.system_neutral2_300)
    protected val accent get() = c(android.R.color.system_accent1_600, android.R.color.system_accent1_200)
    protected val onAccent get() = c(android.R.color.system_accent1_0, android.R.color.system_accent1_800)

    protected fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = resources.configuration.layoutDirection; setPadding(d(20), d(28), d(20), d(28)) }
    protected fun show(col: View) {
        setContentView(EdgeInsets.wrap(this, ScrollView(this).apply { isFillViewport = true; addView(col) }, ground))
        window.insetsController?.setSystemBarsAppearance(if (dark) 0 else BARS, BARS)
    }

    /** One line of a card: what it is, why, and its state or its button at the end. */
    protected inner class Row(title: String, why: String, tap: (() -> Unit)?) {
        val name = text(title, 17f, ink); val note = text(why, 14f, soft).apply { visibility = if (why.isEmpty()) View.GONE else View.VISIBLE }
        val end = text("", 14f, onAccent, bold = true).apply { gravity = Gravity.CENTER; setPadding(d(16), d(8), d(16), d(8)) }
        val view = LinearLayout(this@Screen).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(d(18), d(12), d(14), d(12)); minimumHeight = d(64)
            addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(note) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = d(8) })
            addView(end)
            if (tap != null) { background = RippleDrawable(ColorStateList.valueOf(soft and 0x22FFFFFF), null, round(card, 20)); setOnClickListener { tap() } }
        }
        fun plain(s: String) { end.text = s; end.background = null; end.setTextColor(soft) }
        fun button(s: String) { end.text = s; end.background = round(accent, 20); end.setTextColor(onAccent) }
        /** The chosen one of several. */
        fun chosen(yes: Boolean) { end.text = if (yes) "✓" else ""; end.background = null; end.setTextColor(accent); name.setTextColor(if (yes) accent else ink); view.isSelected = yes }
    }

    protected fun d(v: Int) = (v * dp).toInt()
    protected fun gap(top: Int) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = d(top) }
    protected fun round(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = r * dp }
    protected fun box() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = round(card, 20); clipToOutline = true }
    protected fun line() = View(this).apply { setBackgroundColor(soft and 0x26FFFFFF); layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 1).apply { marginStart = d(18); marginEnd = d(18) } }
    protected fun head(s: Int) = text(getString(s), 14f, accent, bold = true)
    protected fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply { text = s; textSize = size; setTextColor(color); textAlignment = View.TEXT_ALIGNMENT_VIEW_START; setLineSpacing(0f, 1.12f); if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    companion object { private const val BARS = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS }
}
