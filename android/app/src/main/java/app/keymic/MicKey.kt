package app.keymic

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.abs

/** The key itself. At rest it is one more icon of the keyboard's top row; while it listens it fills with the moving colours of an AI and breathes with the voice. */
@SuppressLint("ViewConstructor")
class MicKey(ctx: Context, private val onTap: () -> Unit, private val onDrag: (x: Float, y: Float, done: Boolean) -> Unit) : View(ctx) {
    var look = Look(0xFFEEECF6.toInt(), 0xFF303038.toInt(), 0xFFFFFFFF.toInt(), true); set(v) { if (field != v) { field = v; invalidate() } }
    /** In a row of the keyboard it is one more icon; on the top edge the keyboard's own body swells up around it. */
    var tab = false; set(v) { if (field != v) { field = v; body.rewind(); setLayerType(if (v) LAYER_TYPE_SOFTWARE else LAYER_TYPE_NONE, null); invalidate() } }    // software: the smoothest edge on every graphics chip
    private val body = Path()
    @Volatile var level = 0f

    private val dp = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var on = 0f; private var press = 0f; private var wave = 0f
    private var onAnim: ValueAnimator? = null; private var pressAnim: ValueAnimator? = null
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)

    private val turn = android.graphics.Matrix()
    private val ai = android.graphics.SweepGradient(0f, 0f, intArrayOf(0xFF3F7BF0.toInt(), 0xFF8E5CF0.toInt(), 0xFFD9558F.toInt(), 0xFF2A9FD0.toInt(), 0xFF3F7BF0.toInt()), null)

    companion object {
        private const val PLATE = 17f                                       // the radius of Gboard's own plate, measured on Android 17
        const val UNDER = 3                                                // px of the tab that lie on the keyboard, so no hairline shows
    }

    init { contentDescription = ctx.getString(R.string.key); isHapticFeedbackEnabled = true }

    var listening = false
        set(v) {
            if (field == v) return
            field = v; isSelected = v
            contentDescription = context.getString(if (v) R.string.key_on else R.string.key)
            onAnim?.cancel()
            onAnim = ValueAnimator.ofFloat(on, if (v) 1f else 0f).apply { duration = 220; interpolator = ease; addUpdateListener { on = it.animatedValue as Float; invalidate() }; start() }
        }

    /** From one colour to the next without a jump. */
    fun turnTo(l: Look) {
        if (l == look) return
        val a = look
        ValueAnimator.ofFloat(0f, 1f).apply { duration = 240; addUpdateListener { val t = it.animatedValue as Float; look = if (t >= 1f) l else Look(mix(a.back, l.back, t), mix(a.ink, l.ink, t), mix(a.plate, l.plate, t), l.solid) }; start() }
    }

    private fun press(to: Float) {
        pressAnim?.cancel()
        pressAnim = ValueAnimator.ofFloat(press, to).apply { duration = if (to > 0) 60 else 180; addUpdateListener { press = it.animatedValue as Float; invalidate() }; start() }
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = if (tab) height / 2f + dp else height / 2f; val r = minOf(width, height) / 2f
        p.style = Paint.Style.FILL
        if (tab) { p.color = look.back; c.drawPath(swell(), p) }
        else if (look.solid) c.drawColor(look.back)                      // hides what the keyboard draws under us
        val round = PLATE * dp
        if (look.plate != look.back || !look.solid) { p.color = look.plate; c.drawCircle(cx, cy, round, p) }

        if (press > 0 && on < 1f) { p.color = alpha(look.ink, (30 * press).toInt()); c.drawCircle(cx, cy, round, p) }
        if (on > 0f) {
            wave += (level - wave) * if (level > wave) 0.45f else 0.12f
            p.color = alpha(0xFF8E66F5.toInt(), (70 * on).toInt()); c.drawCircle(cx, cy, (round + (r - (if (tab) 1.5f * dp else 0f) - round) * wave) * on, p)
            // the disc carries the same moving colours as the light on the keyboard's edge
            turn.setRotate((android.os.SystemClock.uptimeMillis() % 6000) * 0.06f); turn.postTranslate(cx, cy); ai.setLocalMatrix(turn)
            p.color = -1; p.shader = ai; c.drawCircle(cx, cy, round * on, p); p.shader = null
        }
        p.color = mix(look.ink, -1, on)
        // Gboard's microphone, measured on Android 17 in dp from the plate's middle: capsule, cup and stem, all with round ends.
        c.drawRoundRect(cx - 3 * dp, cy - 10.1f * dp, cx + 3 * dp, cy + 2 * dp, 3 * dp, 3 * dp, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * dp; p.strokeCap = Paint.Cap.ROUND
        val b = 5.95f * dp; val m = cy - 1.1f * dp
        c.drawArc(cx - b, m - b, cx + b, m + b, 10f, 160f, false, p)
        c.drawLine(cx, m + b, cx, cy + 8.1f * dp, p)
        p.style = Paint.Style.FILL
        if (listening) postInvalidateOnAnimation()
    }

    /** One line that leaves the keyboard's edge level, bends up, rounds over and comes back level: no corner where the two meet. */
    private fun swell(): Path {
        if (!body.isEmpty) return body
        val w = width.toFloat(); val h = height - UNDER.toFloat(); val f = 14 * dp; val k = 0.55f
        val top = 1.5f * dp; val q = 17 * dp                              // f: the soft joint, q: the round shoulder
        body.moveTo(0f, h + UNDER); body.lineTo(0f, h)
        body.cubicTo(f * k, h, f, h - f * (1 - k), f, h - f)
        body.lineTo(f, top + q)
        body.cubicTo(f, top + q * (1 - k), f + q * (1 - k), top, f + q, top)
        body.lineTo(w - f - q, top)
        body.cubicTo(w - f - q * (1 - k), top, w - f, top + q * (1 - k), w - f, top + q)
        body.lineTo(w - f, h - f)
        body.cubicTo(w - f, h - f * (1 - k), w - f * k, h, w, h)
        body.lineTo(w, h + UNDER); body.close()
        return body
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); body.rewind() }

    private fun alpha(c: Int, a: Int) = (c and 0xFFFFFF) or (a.coerceIn(0, 255) shl 24)
    private fun mix(a: Int, b: Int, t: Float): Int {
        fun m(s: Int): Int = (((a ushr s) and 255) * (1 - t) + ((b ushr s) and 255) * t).toInt() shl s
        return m(24) or m(16) or m(8) or m(0)
    }

    private var x0 = 0f; private var y0 = 0f; private var dragging = false
    private var grabX = 0f                                              // where on the key the finger took it, so it never jumps under the finger

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; grabX = e.x - width / 2f; dragging = false; press(1f); performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
            MotionEvent.ACTION_MOVE ->
                if (dragging) onDrag(e.rawX - grabX, e.rawY, false)
                else if (abs(e.rawX - x0) > 10 * dp || abs(e.rawY - y0) > 20 * dp) { dragging = true; press(0f); performHapticFeedback(HapticFeedbackConstants.GESTURE_START); onDrag(e.rawX - grabX, e.rawY, false) }
            MotionEvent.ACTION_UP -> { press(0f); if (dragging) onDrag(e.rawX - grabX, e.rawY, true) else performClick(); dragging = false }
            MotionEvent.ACTION_CANCEL -> { press(0f); if (dragging) onDrag(e.rawX - grabX, e.rawY, true); dragging = false }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); onTap(); return true }
}
