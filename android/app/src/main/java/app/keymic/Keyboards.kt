package app.keymic

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * What we know of one keyboard. To support another one well, add one line to [Keyboards.all]; a keyboard that is not in
 * the list still works with [Keyboards.other], since its colours are read off the screen and the user can drag the key.
 *
 * [strip] is the height of the keyboard's top row and [side] how far the key's middle stands from the right edge, in dp.
 * [own] finds the keyboard's own microphone among its views: when it is there, our key stands exactly on it.
 */
class Keyboard(val pkg: String, val strip: Float, val side: Float, val own: Regex?)

object Keyboards {
    private val mic = Regex("voice|\\bmic|microphone|صوتی|میکروفون|گفتار", RegexOption.IGNORE_CASE)
    private val all = listOf(
        Keyboard("com.google.android.inputmethod.latin", strip = 44f, side = 23.3f, own = mic),
    )
    private val other = Keyboard("", strip = 44f, side = 26f, own = mic)

    fun of(pkg: String) = all.firstOrNull { it.pkg == pkg } ?: other

    /** Where the key goes, on the screen. [box] is the keyboard's visible rectangle. */
    fun slot(k: Keyboard, root: AccessibilityNodeInfo?, box: Rect, dp: Float): Rect {
        val size = (44 * dp).toInt()
        val own = k.own?.let { find(root, it, box, dp) }
        val cx = own?.centerX() ?: (box.right - k.side * dp).toInt()
        val cy = own?.centerY() ?: (box.top + k.strip * dp / 2).toInt()
        val w = maxOf(size, minOf(own?.width() ?: 0, (56 * dp).toInt())); val h = maxOf((40 * dp).toInt(), minOf(own?.height() ?: 0, (48 * dp).toInt()))
        return Rect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)          // even sides, so our middle is exactly the keyboard's
    }

    private fun find(root: AccessibilityNodeInfo?, what: Regex, box: Rect, dp: Float): Rect? {
        val todo = ArrayDeque<AccessibilityNodeInfo>(); root?.let { todo.add(it) }
        var seen = 0; val r = Rect()
        while (todo.isNotEmpty() && seen++ < 400) {
            val n = todo.removeFirst()
            val name = (n.contentDescription?.toString() ?: "") + " " + (n.viewIdResourceName?.substringAfter('/') ?: "")
            if (n.isVisibleToUser && what.containsMatchIn(name)) {
                n.getBoundsInScreen(r)
                if (box.contains(r.centerX(), r.centerY()) && r.width() in (20 * dp).toInt()..(90 * dp).toInt() && r.height() in (20 * dp).toInt()..(90 * dp).toInt()) return Rect(r)
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { todo.add(it) }
        }
        return null
    }
}
