package app.keymic

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import java.util.concurrent.Executors

/** Watches for the keyboard, stands the key on it in its own colours, and types what is heard at the cursor. Nothing it hears leaves the phone. */
class KeyMicService : AccessibilityService() {
    companion object { @Volatile var on: KeyMicService? = null }

    private val h = Handler(Looper.getMainLooper())
    private val eye = Executors.newSingleThreadExecutor()
    private val sounds by lazy { Sounds(this) }
    private val prefs by lazy { getSharedPreferences("keymic", MODE_PRIVATE) }
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private var method: Editor? = null

    @Volatile private var key: MicKey? = null
    private val lp = LayoutParams(0, 0, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS or LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.LEFT; layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS; setFitInsetsTypes(0); title = "KeyMic" }
    @Volatile private var board = Rect(); private var slot = Rect(); private var boardPkg = ""; private var shotAt = 0L; private var since = 0L

    private var field = ""
    private val quit = Runnable { leave() }
    private val closed = Runnable { end("closed") }
    /** The field went away and none came back. */
    private val left = Runnable { end("field") }

    /** Android's own door for typing into the focused field without being the keyboard. */
    inner class Editor : InputMethod(this@KeyMicService) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            super.onStartInput(attribute, restarting)
            val f = "${attribute.packageName}|${attribute.fieldId}"
            h.removeCallbacks(left); h.removeCallbacks(quit); rest = null
            // Many apps restart the very same field while the user speaks (WhatsApp and Telegram do): only another field ends it.
            if (Ear.listening && field.isNotEmpty() && f != field) end("field")
            field = f
            soon()
        }
        override fun onFinishInput() { super.onFinishInput(); h.removeCallbacks(left); h.postDelayed(left, 700); h.removeCallbacks(quit); h.postDelayed(quit, 40); soon() }
    }

    override fun onCreateInputMethod(): InputMethod = Editor().also { method = it }
    override fun onServiceConnected() { super.onServiceConnected(); on = this; Ear.prepare(this); sounds; soon() }
    override fun onInterrupt() = end("field")
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); stale = 0; hide(); soon() }
    override fun onUnbind(i: Intent?): Boolean { end("field"); hide(); on = null; return super.onUnbind(i) }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED || e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) soon()
    }

    // ---- standing on the keyboard ----------------------------------------------------------------------------------

    private val look = Runnable { try { look() } catch (e: Exception) { Log.e("KeyMic", "look", e) } }
    /** Now, and again while the keyboard finishes its slide or changes its rows. */
    private fun soon() { h.removeCallbacks(look); for (d in longArrayOf(0, 120, 280, 600)) h.postDelayed(look, d) }

    private fun look() {
        val w = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.displayId == Display.DEFAULT_DISPLAY }
        val dp = resources.displayMetrics.density
        val box = Rect(); w?.getBoundsInScreen(box)
        val info = method?.takeIf { it.currentInputStarted }?.currentInputEditorInfo
        if (w == null || info == null || !talkable(info) || box.height() < 120 * dp) {
            since = 0; stale = 0
            leave()                                                     // the key goes with the keyboard, at once
            if (Ear.listening) { h.removeCallbacks(closed); h.postDelayed(closed, 700) }    // the ear waits a moment: some apps only blink the keyboard
            return
        }
        h.removeCallbacks(closed)
        val now = System.currentTimeMillis()
        if (key == null && now < stale) return
        ime = w.root
        if (since == 0L) since = now
        if (key == null && now - since < 110) return                  // let the keyboard come up first
        boardPkg = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/') ?: ""
        val s = if (dragging) slot else Keyboards.slot(Keyboards.of(boardPkg), w.root, box, dp)
        val moved = s != slot || box != board
        board = box; slot = s
        if (key == null) show() else if (moved && !dragging) place()
        if (moved || now - shotAt > 1500) paint(w)
    }

    private fun talkable(i: EditorInfo): Boolean {
        val c = i.inputType and InputType.TYPE_MASK_CLASS; val v = i.inputType and InputType.TYPE_MASK_VARIATION
        if (i.inputType == InputType.TYPE_NULL) return false
        if (c == InputType.TYPE_CLASS_TEXT) return v != InputType.TYPE_TEXT_VARIATION_PASSWORD && v != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD && v != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        return false                                                    // numbers, phone and dates have no top row
    }

    private fun night() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
    private fun lookKey() = "look2|$boardPkg|${night()}"

    /** The places where the key joins the keyboard. It is never anywhere else, also not while it is being moved. */
    private enum class Dock { HOME, ROW, EDGE, FOOT }
    private var dock = Dock.EDGE
    /** Px from the top of the keyboard's window down to where its body is really drawn: some keyboards keep a clear strip up there. */
    private var lift = 0
    private fun liftKey() = "lift|$boardPkg|${resources.configuration.orientation}|${board.height()}"
    private var mid = 0f                                                // how far the key's middle stands from the right edge, dp

    private fun dockKey() = "dock2|$boardPkg|${resources.configuration.orientation}"
    private fun recallDock() {
        val v = prefs.getString(dockKey(), null)?.split(",")
        dock = v?.let { Dock.valueOf(it[0]) } ?: Dock.EDGE; mid = v?.get(1)?.toFloat() ?: (board.width() / 2f / resources.displayMetrics.density)   // the middle: a chat keeps Send on the right and its plus on the left
    }

    /** The key's rectangle on its dock. */
    private fun spot(): Rect {
        val dp = resources.displayMetrics.density
        if (dock == Dock.HOME) return Rect(slot)
        val w = if (dock == Dock.EDGE) (72 * dp).toInt() else (44 * dp).toInt()
        val x = (board.right - mid * dp - w / 2f).toInt().coerceIn(board.left, maxOf(board.left, board.right - w))
        return when (dock) {
            Dock.EDGE -> { val t = (40 * dp).toInt(); val y = board.top + lift + MicKey.UNDER; Rect(x, y - t, x + w, y) }
            Dock.FOOT -> { val t = (40 * dp).toInt(); val b = board.bottom - (4 * dp).toInt(); Rect(x, b - t, x + w, b) }
            else -> Rect(x, slot.centerY() - slot.height() / 2, x + w, slot.centerY() - slot.height() / 2 + slot.height())
        }
    }

    private fun aim() { lift = prefs.getInt(liftKey(), 0); val s = spot(); lp.width = s.width(); lp.height = s.height(); lp.x = s.left; lp.y = s.top; key?.tab = dock == Dock.EDGE }

    private fun show() {
        val k = MicKey(this, ::tap, ::drag)
        Look.of(prefs.getString(lookKey(), null))?.let { k.look = it }
        recallDock(); key = k; aim(); k.alpha = 0f; k.listening = Ear.listening
        try { wm.addView(k, lp); k.animate().alpha(1f).setDuration(110).start(); shine(); rest = null; watcher.removeCallbacks(watch); watcher.postDelayed(watch, 400); h.removeCallbacks(chameleon); h.postDelayed(chameleon, 700) } catch (e: Exception) { key = null; Log.e("KeyMic", "show", e) }
    }

    private fun place() { val k = key ?: return; aim(); try { wm.updateViewLayout(k, lp) } catch (_: Exception) {}; shine() }

    /** Down with the keyboard: a short drop into its edge, never a stay in the air. */
    private fun leave() {
        val k = key ?: return; key = null; dragging = false; dark()
        k.animate().cancel(); k.animate().alpha(0f).translationY(k.height * 0.6f).setDuration(70).withEndAction { try { wm.removeViewImmediate(k) } catch (_: Exception) {} }.start()
    }

    // ---- the first sign that the keyboard goes -------------------------------------------------------------------------

    /** Android tells of a closed keyboard only after its slide, half a second late. The field being written in moves down the moment the slide begins, so that is watched. */
    private val watcher by lazy { Handler(android.os.HandlerThread("watch").apply { start() }.looper) }
    @Volatile private var rest: Int? = null                             // where the field's lower edge stands while the keyboard is up
    @Volatile private var ime: android.view.accessibility.AccessibilityNodeInfo? = null
    private var stale = 0L                                              // until then Android's own list may still name the keyboard that just left
    private val watch = object : Runnable {
        override fun run() {
            if (key == null) return
            try {
                val edge = board.top + lift; val near = (8 * resources.displayMetrics.density).toInt()
                val f = findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT); val r = Rect(); f?.getBoundsInScreen(r)
                val was = rest
                val fell = f != null && f.refresh() && run { f.getBoundsInScreen(r); if (r.bottom <= edge + near) { rest = r.bottom; false } else was != null && r.bottom > edge + 2 * near }
                val shut = ime?.let { !it.refresh() || !it.isVisibleToUser } ?: false
                if (fell || shut) { Log.i("KeyMic", if (fell) "leaves: field fell" else "leaves: keyboard shut"); h.post { if (key != null && !dragging) { stale = System.currentTimeMillis() + 600; leave(); h.postDelayed(look, 620) } }; return }
            } catch (e: Exception) { Log.i("KeyMic", "watch $e") }
            watcher.postDelayed(this, 50)
        }
    }

    // ---- the light -------------------------------------------------------------------------------------------------

    private var glow: Glow? = null
    private val gp = LayoutParams(0, 0, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS or LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.LEFT; layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS; setFitInsetsTypes(0); title = "KeyMicGlow" }

    /** Lights the keyboard's edge while it listens, and follows the key when it slides. */
    private fun shine() {
        if (!Ear.listening || key == null) return
        val dp = resources.displayMetrics.density; val top = board.top + lift - (Glow.ABOVE * dp).toInt()
        val g = glow ?: Glow(this); val s = spot()
        g.edge = Glow.ABOVE * dp; g.tab = dock == Dock.EDGE; g.keyX = s.exactCenterX() - board.left; g.keyY = s.exactCenterY() - top
        gp.x = board.left; gp.y = top; gp.width = board.width(); gp.height = ((Glow.ABOVE + Glow.BELOW) * dp).toInt()
        try { if (glow == null) { glow = g; wm.addView(g, gp); g.turn(true) } else wm.updateViewLayout(g, gp) } catch (e: Exception) { glow = null; Log.e("KeyMic", "glow", e) }
    }
    private fun dim() { val g = glow ?: return; glow = null; g.turn(false) { h.post { try { wm.removeViewImmediate(g) } catch (_: Exception) {} } } }
    private fun dark() { glow?.let { try { wm.removeViewImmediate(it) } catch (_: Exception) {} }; glow = null }

    /** While it stands there it keeps looking, so a new theme, a shaded bar or another panel of the keyboard colours it within two seconds. */
    private val chameleon = object : Runnable { override fun run() { if (key == null) return; if (!dragging) { shotAt = 0; look.run() }; h.postDelayed(this, 1500) } }

    private fun hide() {
        dark(); key?.let { try { wm.removeViewImmediate(it) } catch (_: Exception) {} }; key = null; dragging = false }

    /** The key slides along the keyboard under the finger and jumps from dock to dock like a magnet; it is never loose. */
    private var dragging = false
    private fun drag(x: Float, y: Float, done: Boolean) {
        val dp = resources.displayMetrics.density; val was = dock
        dragging = true
        mid = ((board.right - x) / dp).coerceIn(22f, maxOf(22f, board.width() / dp - 22f))
        dock = when {
            y < board.top + lift -> Dock.EDGE
            y > board.bottom - 64 * dp -> Dock.FOOT
            kotlin.math.abs(x - slot.centerX()) < 22 * dp -> Dock.HOME
            else -> Dock.ROW
        }
        if (dock == Dock.EDGE) mid = mid.coerceIn(48f, maxOf(48f, board.width() / dp - 48f))    // clear of the keyboard's round corners
        if (dock != was) key?.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        place()
        if (!done) return
        dragging = false
        prefs.edit().putString(dockKey(), "$dock,$mid").apply()
        shotAt = 0; soon()
    }

    // ---- the keyboard's colours --------------------------------------------------------------------------------------

    private var maybe: Pair<Look, Int>? = null                          // the last picture's answer, not believed until a second picture says the same
    @Volatile private var eyeing = false
    /** A picture taken while the keyboard still slides shows its white keys where the bar will be. So one picture is never believed: only two equal answers in a row, from a keyboard that has not moved between them, colour the key and are remembered. */
    private fun believe(l: Look, top: Int, pkg: String, edge: String, box: Rect) {
        if (box != board) { again(); return }
        if (maybe != l to top) { maybe = l to top; again(); return }
        if (top != prefs.getInt(edge, 0)) { prefs.edit().putInt(edge, top).apply(); if (key != null && !dragging) place() }
        prefs.edit().putString(pkg, l.toString()).apply()
        if (key?.look != l) Log.i("KeyMic", "colour $l")
        key?.turnTo(l)
    }
    private val another = Runnable { shotAt = 0; look.run() }
    private fun again() { h.removeCallbacks(another); h.postDelayed(another, 380) }     // Android allows one picture in a third of a second

    private fun paint(w: AccessibilityWindowInfo) {
        if (eyeing) return
        eyeing = true
        shotAt = System.currentTimeMillis()
        val box = Rect(board); val spot = spot(); val home = Rect(slot); val pkg = lookKey(); val edge = liftKey()
        if (dock == Dock.EDGE) spot.offset(0, spot.height() + 6)          // the ground just under the tab is what it must continue
        val dp = resources.displayMetrics.density; val full = wm.maximumWindowMetrics.bounds; val alone = Build.VERSION.SDK_INT >= 34
        val got = object : TakeScreenshotCallback {
            override fun onSuccess(r: ScreenshotResult) {
                try {
                    val b = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    r.hardwareBuffer.close(); if (b == null) { eyeing = false; return }
                    // The picture of the keyboard's window alone hangs from the bottom of the screen; a full picture is the screen.
                    val oy = full.height() - b.height; val ox = if (b.width >= full.width()) 0 else box.left
                    spot.offset(-ox, -oy); home.offset(-ox, -oy)
                    val row = Rect(box.left - ox, box.top - oy, box.right - ox, box.top - oy + (48 * dp).toInt())
                    val top = if (alone) Paints.top(b, spot.left, spot.right, row.top, (64 * dp).toInt()) else 0
                    val l = if (top == null) null else Paints.read(b, spot, home, row, dp, if (dock == Dock.EDGE) row.top + top else null); b.recycle()
                    h.post { eyeing = false; if (l == null || top == null) again() else if (!dragging) believe(l, top, pkg, edge, box) }
                } catch (e: Exception) { eyeing = false; Log.e("KeyMic", "paint", e) }
            }
            override fun onFailure(code: Int) { eyeing = false; if (key != null) h.post { again() } }
        }
        // The keyboard's window only, never the app behind it, where Android can do that (14 and newer).
        if (alone) takeScreenshotOfWindow(w.id, eye, got) else takeScreenshot(Display.DEFAULT_DISPLAY, eye, got)
    }

    // ---- listening and typing ----------------------------------------------------------------------------------------

    /** One stretch of speaking. [gone]: the field spoken into is no longer the one with the cursor. */
    private class Talk { @Volatile var gone = false; var text: Transcript? = null }
    @Volatile private var talk = Talk()

    private fun end(why: String) { if (why == "field" || why == "closed") talk.gone = true; if (Ear.listening) { Ear.stop(why); silent() } }
    private fun silent() { sounds.play(false); key?.listening = false; key?.level = 0f; dim() }

    private fun tap() {
        if (Ear.listening) { Ear.stop("tap"); silent(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return
        }
        val me = Talk(); talk = me; key?.listening = true
        sounds.play(true)
        Ear.start(this, Packs.choice(this), object : Ear.Listener {
            override fun onLevel(level: Float) { key?.level = level; glow?.level = level }
            override fun onText(json: String) { if (!me.gone) type(me, me.text ?: Transcript(wordBefore()).also { me.text = it }, json) }
            override fun onTongue(at: Double) { me.text?.restart(at) }
            override fun onEnd(why: String) { h.post { if (talk === me && !Ear.listening && why != "tap" && why != "field" && why != "closed") silent(); Log.i("KeyMic", "end $why, typed ${me.text != null}"); if (why == "mic" || why == "silenced" || why == "engine" || (me.text == null && why != "field" && why != "closed")) tell(why) } }
        })
        shine()
    }

    private fun tell(why: String) = Toast.makeText(this, when (why) { "engine" -> R.string.no_engine; "mic", "silenced" -> R.string.no_mic; else -> R.string.no_words }, Toast.LENGTH_LONG).show()

    private fun before(n: Int): String? {
        val s = method?.currentInputConnection?.getSurroundingText(n, 0, 0) ?: return null
        return s.text.toString().substring(0, s.selectionStart.coerceIn(0, s.text.length))
    }
    private fun wordBefore() = before(1)?.lastOrNull()?.isWhitespace() == false

    private fun type(me: Talk, t: Transcript, json: String) {
        val c = method?.currentInputConnection ?: return
        if (t.live.isNotEmpty()) { val b = before(t.live.length); if (b != null && b != t.live) t.letGo(b.lastOrNull()?.isWhitespace() == false) }
        val e = t.edits(json)
        if (me.gone) return
        if (e.erase > 0) c.deleteSurroundingText(e.erase, 0)
        if (e.type.isEmpty()) return
        // A word being typed by hand is still loose in the keyboard, and Android lets the next text replace it: if it went, it comes back.
        val own = before(60)?.takeLastWhile { !it.isWhitespace() } ?: ""
        c.commitText(e.type, 1, null)
        if (own.isEmpty()) return
        val now = before(own.length + e.type.length) ?: return
        if (!now.endsWith(own + e.type) && now.endsWith(e.type)) { Log.i("KeyMic", "the typed word comes back"); c.deleteSurroundingText(e.type.length, 0); c.commitText(own + e.type, 1, null) }
    }
}
