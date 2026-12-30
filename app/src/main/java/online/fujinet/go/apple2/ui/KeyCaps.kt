package online.fujinet.go.apple2.ui

import kotlin.math.hypot
import kotlin.math.max
import online.fujinet.go.apple2.core.Native

/** One cap of the machine's keyboard; [index] is the native side's number for it. */
data class Cap(
    val index: Int, val legend: String, val shifted: String, val box: Box, val kind: Int,
    /** What is cut out of its top left corner: the IIgs's return key. */
    val notchW: Float = 0f, val notchH: Float = 0f,
) {
    val blank get() = kind == BLANK
    /** An Apple key of the //e, which is a button of the game port too. */
    val apple get() = kind == APPLE
    val modifier get() = kind == MODIFIER
    val name get() = legend.lowercase()

    companion object {
        const val SPACE = 1
        const val SPECIAL = 2
        const val MODIFIER = 3
        const val LOCK = 4
        const val APPLE = 5
        const val RESET = 6
        const val BLANK = 7
    }
}

/**
 * The keyboard of the machine that runs, in its own units: a key and the gap
 * beside it are 1.1 wide. A narrow screen gets the same keys in ten columns,
 * where the real one has fifteen or more.
 */
data class KeyCaps(val caps: List<Cap>, val width: Float, val height: Float) {

    /** The cap nearest to a point, in units, and so none between two; -1 beside them all. */
    fun hit(x: Float, y: Float): Int {
        var best = -1
        var bestD = 0.6f
        for (cap in caps) {
            val b = cap.box
            if (cap.blank || (x - b.x < cap.notchW && y - b.y < cap.notchH)) continue
            val d = hypot(max(0f, max(b.x - x, x - b.right)), max(0f, max(b.y - y, y - b.bottom)))
            if (d < bestD) { bestD = d; best = cap.index }
        }
        return best
    }

    fun at(index: Int) = caps.first { it.index == index }

    /** The cap that an arrow goes to from [from]: the nearest that way, and straight before aslant. */
    fun beside(from: Int, dx: Int, dy: Int): Int {
        val f = at(from).box
        return caps.filter { cap ->
            val b = cap.box
            !cap.blank && cap.index != from &&
                if (dx != 0) dx * (b.cx - f.cx) > 0 && b.y < f.bottom - 0.2f && f.y < b.bottom - 0.2f else dy * (b.cy - f.cy) > 0.5f
        }.minByOrNull { cap ->
            val b = cap.box
            if (dx != 0) dx * (b.cx - f.cx) else dy * (b.cy - f.cy) * 100 + max(0f, max(b.x - f.cx, f.cx - b.right)) * 10 + kotlin.math.abs(b.cx - f.cx)
        }?.index ?: from
    }

    /** The same keys for a phone held upright. */
    fun compact(): KeyCaps {
        val out = ArrayList<Cap>()
        fun row(y: Int, vararg keys: Pair<String, Float>) {
            var x = 0f
            for ((name, w) in keys) {
                val cap = caps.firstOrNull { it.name == name && !it.blank }
                if (cap != null) out += cap.copy(box = Box(x, y * PITCH, w * PITCH - GAP, 1f), notchW = 0f, notchH = 0f)
                x += w * PITCH
            }
        }
        fun plain(text: String) = text.map { it.toString() to 1f }.toTypedArray()
        val open = if (caps.any { it.name == "command" }) "command" else "open"
        row(0, *plain("1234567890"))
        row(1, *plain("qwertyuiop"))
        row(2, *plain("asdfghjkl"), "delete" to 1f)
        row(3, "shift" to 1.5f, *plain("zxcvbnm"), "return" to 1.5f)
        row(4, "esc" to 1f, "tab" to 1f, *plain(",./;'-=`"))
        row(5, "control" to 1.4f, open to 1.3f, "" to 3f, "option" to 1.3f, *plain("[]\\"))
        row(6, "caps lock" to 1.4f, "reset" to 1.4f, "←" to 1.8f, "→" to 1.8f, "↓" to 1.8f, "↑" to 1.8f)
        return KeyCaps(out, 10 * PITCH - GAP, 7 * PITCH - GAP)
    }

    companion object {
        const val GAP = 0.1f
        const val PITCH = 1.1f

        /** What [Native.keyboard] says. */
        fun parse(text: String): KeyCaps {
            val lines = text.lines()
            val (w, h) = lines[0].split('\t').map { it.toFloat() }
            return KeyCaps(lines.drop(1).mapIndexed { i, line ->
                val f = line.split('\t')
                Cap(i, f[0], f[1], Box(f[2].toFloat(), f[3].toFloat(), f[4].toFloat(), f[5].toFloat()), f[6].toInt(), f[7].toFloat(), f[8].toFloat())
            }, w, h)
        }
    }
}
