package app.keymic

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** The keyboard's own colours: its ground, its icons, and the round plate Gboard puts under its microphone (the ground itself when there is none). [solid] is false over a photo theme. */
data class Look(val back: Int, val ink: Int, val plate: Int, val solid: Boolean) {
    val dark get() = Color.luminance(back) < 0.4f
    override fun toString() = "$back,$ink,$plate,${if (solid) 1 else 0}"
    companion object {
        fun of(s: String?) = s?.split(",")?.takeIf { it.size == 4 }?.let { Look(it[0].toInt(), it[1].toInt(), it[2].toInt(), it[3] == "1") }
    }
}

object Paints {
    /**
     * [shot] is a picture of the keyboard, [spot] our key on it, [row] the keyboard's top row. The ground is the most
     * common colour in a thin frame around the key, the plate is what lies round the microphone at [home], and the ink is the colour of the keyboard's own icons in that row.
     */
    fun read(shot: Bitmap, spot: Rect, home: Rect, row: Rect, dp: Float, edge: Int? = null): Look? {
        val frame = HashMap<Int, Int>(); var n = 0
        fun see(x: Int, y: Int, into: HashMap<Int, Int>): Boolean {
            if (x < 0 || y < 0 || x >= shot.width || y >= shot.height) return false
            val c = shot.getPixel(x, y); if (Color.alpha(c) < 250) return false
            into.merge(c, 1, Int::plus); return true
        }
        for (g in 1..3) {
            for (x in spot.left..spot.right step 2) { if (see(x, spot.top - g, frame)) n++; if (see(x, spot.bottom + g, frame)) n++ }
            for (y in spot.top..spot.bottom step 2) { if (see(spot.left - g, y, frame)) n++; if (see(spot.right + g, y, frame)) n++ }
        }
        if (n < 20) return null
        // Like a chameleon it takes the colour of what it stands on: the most common colour of the bar right under its foot, near shades counted together.
        val under = HashMap<Int, Int>(); var m = 0
        val foot = if (edge != null) edge + (2 * dp).toInt()..edge + (7 * dp).toInt() else IntRange.EMPTY
        for (y in foot) for (x in spot.left..spot.right step 3) if (see(x, y, under)) m++
        val from = if (m > 40) under else frame
        val top = from.entries.sortedByDescending { it.value }.take(6)
        val back = top.maxBy { t -> from.entries.sumOf { if (near(it.key, t.key)) it.value else 0 } }.key
        val solid = m > 40 || frame.entries.filter { near(it.key, back) }.sumOf { it.value } > n * 0.7f
        val ring = HashMap<Int, Int>()                                    // 14 dp out: past the icon, still on the plate
        for (a in 0 until 24) see((home.centerX() + 14 * dp * cos(a * PI / 12)).toInt(), (home.centerY() + 14 * dp * sin(a * PI / 12)).toInt(), ring)
        val plate = ring.maxByOrNull { it.value }?.takeIf { it.value >= 14 }?.key ?: back
        // Icons are thin: their full colour covers little of the row, so look for the most contrasting colour that repeats.
        val seen = HashMap<Int, Int>(); var all = 0
        for (y in row.top until row.bottom step 2) for (x in row.left until row.right step 2) if (see(x, y, seen)) all++
        val ink = seen.entries.filter { it.value >= maxOf(6, all / 4000) && Color.alpha(it.key) == 255 }
            .maxByOrNull { contrast(it.key, back) }?.key?.takeIf { solid && contrast(it, back) >= 3f }
        return Look(back, ink ?: if (Color.luminance(back) < 0.4f) 0xFFE3E3E3.toInt() else 0xFF444746.toInt(), plate, solid)
    }

    /** How far below [from] the keyboard's body really begins, between [left] and [right]; null when it cannot be told. */
    fun top(shot: Bitmap, left: Int, right: Int, from: Int, most: Int): Int? {
        fun drawn(y: Int): Boolean {
            var yes = 0; var all = 0
            for (x in maxOf(0, left)..minOf(shot.width - 1, right) step 6) { all++; if (Color.alpha(shot.getPixel(x, y)) >= 250) yes++ }
            return all > 0 && yes >= all * 0.9f
        }
        for (d in 0..most) { val y = from + d; if (y < 0 || y + 4 >= shot.height) return null; if (drawn(y) && drawn(y + 4)) return d }
        return null
    }

    private fun near(a: Int, b: Int) = abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)) < 14

    private fun contrast(a: Int, b: Int): Float {
        val x = Color.luminance(a) + 0.05f; val y = Color.luminance(b) + 0.05f
        return if (x > y) x / y else y / x
    }
}
