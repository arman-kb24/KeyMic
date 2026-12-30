package app.keymic

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.SystemClock
import android.view.View

/** The light of an AI that listens: it runs along the keyboard's top edge and around the key, in one outline, and swells with the voice. Never touchable. */
class Glow(ctx: Context) : View(ctx) {
    private val dp = resources.displayMetrics.density
    private val shader = RuntimeShader(CODE)
    private val p = Paint().apply { this.shader = this@Glow.shader }
    private val born = SystemClock.uptimeMillis()
    private var on = 0f; private var voice = 0f; private var anim: ValueAnimator? = null
    @Volatile var level = 0f
    var edge = 0f; var keyX = 0f; var keyY = 0f; var tab = true

    fun turn(to: Boolean, then: () -> Unit = {}) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(on, if (to) 1f else 0f).apply {
            duration = if (to) 420 else 260
            addUpdateListener { on = it.animatedValue as Float; invalidate(); if (!to && on == 0f) then() }; start()
        }
    }

    override fun onDraw(c: Canvas) {
        if (on <= 0f) return
        voice += (level - voice) * if (level > voice) 0.35f else 0.08f
        shader.setFloatUniform("size", width.toFloat(), height.toFloat())
        shader.setFloatUniform("key", keyX, keyY)
        shader.setFloatUniform("k", edge, dp, if (tab) 1f else 0f)
        shader.setFloatUniform("s", (SystemClock.uptimeMillis() - born) / 1000f, voice, on)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        postInvalidateOnAnimation()
    }

    companion object {
        const val ABOVE = 64; const val BELOW = 10                          // dp of the window over and under the keyboard's edge
        private const val CODE = """
            uniform float2 size; uniform float2 key; uniform float3 k; uniform float3 s;
            float box(float2 p, float2 b, float r) { float2 q = abs(p) - b + r; return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r; }
            float join(float a, float b, float r) { float h = clamp(0.5 + 0.5 * (b - a) / r, 0.0, 1.0); return mix(b, a, h) - r * h * (1.0 - h); }
            half3 tone(float x) {
                x = fract(x) * 4.0;
                half3 a = half3(0.26, 0.52, 0.96), b = half3(0.56, 0.40, 0.96), c = half3(0.93, 0.38, 0.62), d = half3(0.18, 0.78, 0.92);
                if (x < 1.0) return mix(a, b, half(smoothstep(0.0, 1.0, x)));
                if (x < 2.0) return mix(b, c, half(smoothstep(0.0, 1.0, x - 1.0)));
                if (x < 3.0) return mix(c, d, half(smoothstep(0.0, 1.0, x - 2.0)));
                return mix(d, a, half(smoothstep(0.0, 1.0, x - 3.0)));
            }
            half4 main(float2 p) {
                float dp = k.y; float t = s.x; float v = s.y;
                float d = k.x - p.y;
                if (k.z > 0.5) d = join(d, box(p - float2(key.x, k.x - 8.5 * dp), float2(22.0 * dp, 30.0 * dp), 17.0 * dp), 14.0 * dp);
                float far = abs(p.x - key.x) / size.x;
                float wave = 0.72 + 0.28 * sin(p.x / dp * 0.045 - t * 3.1) * sin(p.x / dp * 0.021 + t * 1.7);
                float soft = (3.5 + 12.0 * v) * dp * wave;
                float halo = d > 0.0 ? exp(-d / soft) * (0.42 + 0.5 * v) : exp(d / (1.6 * dp)) * 0.35;
                float line = exp(-abs(d) / (0.9 * dp));
                float reach = exp(-far * far / (0.05 + 0.22 * v + 0.10 * s.z));
                float top = smoothstep(0.0, 14.0 * dp, p.y);
                float a = clamp((halo + 0.85 * line) * reach * top * s.z, 0.0, 1.0);
                half3 c = tone(p.x / size.x * 0.9 + p.y / size.x * 0.6 - t * 0.22);
                return half4(c * half(a), half(a));
            }
        """
    }
}
