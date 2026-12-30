package app.keymic

import android.Manifest
import android.app.LocaleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.LocaleList
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** The first screen: the two switches Android asks for, the language spoken, sounds, the app's own language, and a place to try it. */
class MainActivity : Screen() {
    private val prefs by lazy { getSharedPreferences("keymic", MODE_PRIVATE) }
    private lateinit var mic: Row
    private lateinit var eye: Row
    private lateinit var speech: Row
    private lateinit var sounds: Row
    private lateinit var help: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = column()
        col.addView(text("KeyMic", 32f, ink, bold = true))
        col.addView(text(getString(R.string.intro), 16f, soft), gap(6))

        mic = Row(getString(R.string.mic), getString(R.string.mic_why)) { if (!hasMic()) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) }
        eye = Row(getString(R.string.eye), getString(R.string.eye_why)) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        col.addView(box().apply { addView(mic.view); addView(line()); addView(eye.view) }, gap(24))
        help = text(getString(R.string.restricted), 14f, soft).apply { setPadding(d(4), 0, d(4), 0); setOnClickListener { appInfo() } }
        col.addView(help, gap(10))

        speech = Row(getString(R.string.speech), " ") { startActivity(Intent(this, LanguagesActivity::class.java)) }
        sounds = Row(getString(R.string.sounds), getString(R.string.sounds_why)) { prefs.edit().putBoolean("sounds", !prefs.getBoolean("sounds", true)).apply(); refresh() }
        col.addView(box().apply { addView(speech.view); addView(line()); addView(sounds.view) }, gap(20))

        col.addView(head(R.string.app_language), gap(24))
        col.addView(appLanguage(), gap(8))

        col.addView(head(R.string.try_it), gap(24))
        col.addView(EditText(this).apply {
            hint = getString(R.string.try_hint); textSize = 17f; setTextColor(ink); setHintTextColor(soft); background = round(card, 20); minLines = 3; gravity = Gravity.TOP or Gravity.START
            setPadding(d(18), d(16), d(18), d(16))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }, gap(8))
        col.addView(text(getString(R.string.slide), 14f, soft), gap(10))
        col.addView(text(getString(R.string.beta), 14f, soft), gap(24))
        col.addView(text(getString(R.string.free), 13f, soft), gap(10))
        show(col)
        Ear.prepare(this)
    }

    private fun appInfo() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    override fun onResume() { super.onResume(); refresh() }
    override fun onRequestPermissionsResult(q: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(q, p, r)
        if (!hasMic() && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) appInfo()
        refresh()
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private fun hasEye() = (Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "").contains("$packageName/")
    private fun Row.state(yes: Boolean) = if (yes) plain(getString(R.string.on)) else button(getString(R.string.turn_on))
    private fun refresh() {
        mic.state(hasMic()); eye.state(hasEye()); help.visibility = if (hasEye()) View.GONE else View.VISIBLE
        val v = Packs.choice(this); speech.note.text = (if (v == "auto") getString(R.string.auto) else Packs.name(v.substringAfter(':'))) + "\n" + getString(R.string.speech_hint); speech.plain("›")
        sounds.plain(getString(if (prefs.getBoolean("sounds", true)) R.string.on else R.string.off))
    }

    private fun appLanguage(): View {
        val bar = LinearLayout(this).apply { background = round(card, 24); setPadding(d(4), d(4), d(4), d(4)); isBaselineAligned = false; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        val now = if (resources.configuration.locales[0].language == "fa") "fa" else "en"
        for ((id, name) in listOf("en" to "English", "fa" to "فارسی")) {
            val me = id == now
            bar.addView(text(name, 15f, if (me) onAccent else ink).apply {
                textAlignment = View.TEXT_ALIGNMENT_GRAVITY; gravity = Gravity.CENTER; minHeight = d(44); isSelected = me; background = if (me) round(accent, 20) else null
                setOnClickListener { getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(id) }
            }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        }
        return bar
    }
}
