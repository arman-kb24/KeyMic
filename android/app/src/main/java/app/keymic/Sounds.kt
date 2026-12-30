package app.keymic

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/** The two short sounds: listening, and not listening any more. They follow the media volume, like Google's own voice typing. */
class Sounds(private val ctx: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val on = pool.load(ctx, R.raw.on, 1); private val off = pool.load(ctx, R.raw.off, 1)
    fun play(start: Boolean) {
        if (!ctx.getSharedPreferences("keymic", Context.MODE_PRIVATE).getBoolean("sounds", true)) return
        val id = pool.play(if (start) on else off, 1f, 1f, 1, 0, 1f); android.util.Log.i("KeyMic", "sound ${if (start) "on" else "off"} $id")
    }
    fun close() = pool.release()
}
