package online.fujinet.go.apple2.ui

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/*
 * Where the picture and the touch controls go, for any screen: plain numbers in,
 * plain numbers out, in pixels. The controls are what plugs into the game port,
 * the joystick or the paddles, and the machine's keyboard. Upright they are all
 * below the picture; on its side a phone has the joystick at the picture's
 * edges, and the keyboard under it when asked for.
 */

data class Box(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right get() = x + w
    val bottom get() = y + h
    val cx get() = x + w / 2
    val cy get() = y + h / 2
    fun contains(px: Float, py: Float) = px >= x && px < right && py >= y && py < bottom
    fun inset(d: Float) = Box(x + d, y + d, w - 2 * d, h - 2 * d)
    fun top(height: Float) = copy(h = height)
    fun below(height: Float) = Box(x, y + height, w, h - height)
    fun left(width: Float) = copy(w = width)
    fun after(width: Float) = Box(x + width, y, w - width, h)
    /** A square, or less, in the middle of it. */
    fun middle(mw: Float, mh: Float) = Box(cx - mw / 2, cy - mh / 2, mw, mh)
}

/** BUTTONS are the joystick's two, 0 and 1; BUTTON is one paddle's. */
enum class Kind { STICK, BUTTONS, KNOB, BUTTON, PLUG, MODE }

/** Something to touch: drawn in [box], and hit within [reach]. */
data class Part(val kind: Kind, val box: Box, val reach: Box, val paddle: Int = 0, val label: String = "")

data class Scene(
    val picture: Box,
    /** The panels that the parts lie on. */
    val cases: List<Box> = emptyList(),
    val parts: List<Part> = emptyList(),
    val keyboard: Box? = null,
    /** The keys are in ten columns. */
    val compact: Boolean = false,
) {
    /** The part under a finger. Where reaches overlap the nearest wins. */
    fun hit(x: Float, y: Float): Int {
        var best = -1
        var bestD = Float.MAX_VALUE
        parts.forEachIndexed { i, p ->
            if (p.reach.contains(x, y)) {
                val dx = max(0f, max(p.box.x - x, x - p.box.right))
                val dy = max(0f, max(p.box.y - y, y - p.box.bottom))
                val d = hypot(dx, dy)
                if (d < bestD) { bestD = d; best = i }
            }
        }
        return best
    }
}

// ---- the two buttons beside a stick ----

/** Button 0 and button 1: two squares, a quarter of one apart. */
fun buttonBoxes(b: Box): Pair<Box, Box> = Box(b.x, b.y, b.h, b.h) to Box(b.right - b.h, b.y, b.h, b.h)

/** What a finger at [x] holds of the two, as bits: one, or both where they
 *  meet, so that a thumb laid across holds the two and one rolled sideways
 *  changes between them. */
fun buttonBits(x: Float, b: Box, held: Int = 0): Int {
    val off = (x - b.cx) / b.h                          // in buttons
    val edge = 0.27f + when (held) { 0 -> 0f; 3 -> 0.05f; else -> -0.05f }
    return when { off < -edge -> 1; off > edge -> 2; else -> 3 }
}

// ---- the stick ----

/** Where a stick is pushed to, -1 to 1 on both axes: as far as the finger has
 *  gone from where it came down. The well is square, as the real one is. */
fun analog(dx: Float, dy: Float, travel: Float) =
    (dx / travel).coerceIn(-1f, 1f) to (dy / travel).coerceIn(-1f, 1f)

/** Eight directions, to the stop, by where the finger is from the middle:
 *  the sector it is in, 0 to 7 clockwise from up, or -1. The one that is [held]
 *  gives way a little late, so a thumb resting on a line does not flicker. */
fun sector(dx: Float, dy: Float, radius: Float, held: Int = -1): Int {
    if (hypot(dx, dy) < radius * if (held >= 0) 0.16f else 0.2f) return -1
    val clockwise = Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble()))
    if (held >= 0 && abs(Math.IEEEremainder(clockwise - held * 45, 360.0)) < 27) return held
    return Math.floorMod(Math.round(clockwise / 45).toInt(), 8)
}
fun sectorX(s: Int) = when (s) { 1, 2, 3 -> 1f; 5, 6, 7 -> -1f; else -> 0f }
fun sectorY(s: Int) = when (s) { 7, 0, 1 -> -1f; 3, 4, 5 -> 1f; else -> 0f }

// ---- a paddle's knob ----

/** Where the knob's index points, clockwise from straight up, for -1 to 1. */
const val KNOB_SWEEP = 270f
fun knobDegrees(value: Float) = value * KNOB_SWEEP / 2

/**
 * How far a finger that goes by ([dx], [dy]) at ([x], [y]) from the knob's
 * middle turns it: the way it goes round, so any direction works from any side.
 * Near the middle a small movement would be a large angle, so it counts as if
 * further out.
 */
fun knobTurn(x: Float, y: Float, dx: Float, dy: Float, radius: Float): Float {
    val r2 = max(x * x + y * y, radius * radius * 0.3f)
    return Math.toDegrees(((x * dy - y * dx) / r2).toDouble()).toFloat() / (KNOB_SWEEP / 2)
}

data class LayoutOptions(
    val controls: Boolean = true,
    val keyboard: Boolean = true,
    val paddles: Boolean = false,
    val bothPaddles: Boolean = false,
    val digital: Boolean = false,
    /** The picture's width over its height. */
    val ratio: Float = 4f / 3f,
    /** The whole keyboard's width and height, in its own units. */
    val keysW: Float = 16.4f,
    val keysH: Float = 6.3f,
    val swapSides: Boolean = false,
)

object Layout {
    /** Upright, or so nearly square, such as a fold's cover, that there is no room at the sides. */
    fun upright(w: Float, h: Float, dp: Float) = h >= w || (w < h * 1.3f && w < 600 * dp)

    /** The largest box in [area] with [ratio]. */
    fun fit(area: Box, ratio: Float): Box {
        val w = min(area.w, area.h * ratio)
        return area.middle(w, w / ratio)
    }

    private const val PICTURE_DP = 110
    private const val STICK_DP = 146
    private const val ROW_DP = 36
    private fun rows(compact: Boolean) = if (compact) 7f else 5.6f
    /** Fingers want keys of 34 dp and more: short of that, ten columns. */
    private fun compact(w: Float, dp: Float, o: LayoutOptions) = w / o.keysW * KeyCaps.PITCH < 34 * dp

    /** Upright, the keyboard and the controls both fit below a picture. */
    fun bothFit(w: Float, h: Float, dp: Float, o: LayoutOptions): Boolean =
        !upright(w, h, dp) || h - PICTURE_DP * dp >= (STICK_DP + rows(compact(w, dp, o)) * ROW_DP + 12) * dp

    fun compute(w: Float, h: Float, dp: Float, o: LayoutOptions): Scene {
        val all = Box(0f, 0f, w, h)
        if (!o.controls && !o.keyboard) return Scene(all)
        return Builder(dp, o).run { if (upright(w, h, dp)) portrait(all) else landscape(all) }
    }

    /** The keyboard under the picture, for a remote. */
    fun remote(w: Float, h: Float, o: LayoutOptions): Scene {
        val high = min(h * 0.42f, w * o.keysH / o.keysW)
        val wide = min(w, high * o.keysW / o.keysH * 1.25f)
        return Scene(Box(0f, 0f, w, h - high), keyboard = Box((w - wide) / 2, h - high, wide, high))
    }

    private class Builder(val dp: Float, val o: LayoutOptions) {
        val cases = ArrayList<Box>()
        val parts = ArrayList<Part>()

        fun portrait(all: Box): Scene {
            val small = compact(all.w, dp, o)
            val both = o.keyboard && o.controls && bothFit(all.w, all.h, dp, o)
            val controls = o.controls && (both || !o.keyboard)
            // the least they want, and a low window gives the picture the rest
            val want = (if (o.keyboard) rows(small) * ROW_DP + 6 else 0f) + (if (controls) STICK_DP + 6 else 0)
            val picture = Box(0f, 0f, all.w, min(all.w / o.ratio, max(min(PICTURE_DP * dp, all.h * 0.4f), all.h - want * dp)))
            var room = all.below(picture.h)
            var keys: Box? = null
            if (o.keyboard) {
                val least = if (controls) (STICK_DP + 6) * dp else 0f
                val unit = if (small) 50 * dp else min(all.w / o.keysW * KeyCaps.PITCH * 1.1f, 64 * dp)
                val high = min(room.h - least, rows(small) * unit)
                keys = Box(0f, room.bottom - high, room.w, high)
                room = room.top(room.h - high)
            }
            if (controls) {
                cases += room.inset(3 * dp)
                val inner = room.inset(9 * dp)
                val row = inner.middle(inner.w, min(inner.h, 250 * dp))
                val middle = 74 * dp
                val side = (row.w - middle) / 2
                sides(row.left(side), row.after(row.w - side))
                val chips = Box(row.x + side, row.y, middle, row.h).let { it.middle(it.w, min(it.h, 110 * dp)) }
                chip(Kind.PLUG, chips.top(chips.h / 2))
                chip(Kind.MODE, chips.below(chips.h / 2))
            }
            // a tall screen's rest is the picture's, and the trackpad's
            return Scene(if (controls || keys == null) picture else all.top(keys.y), cases, parts, keys, small)
        }

        fun landscape(all: Box): Scene {
            var upper = all
            var keys: Box? = null
            if (o.keyboard) {
                val high = min(all.h * 0.54f, rows(false) * 60 * dp)
                val wide = min(all.w, high * o.keysW / o.keysH * 1.6f)
                keys = Box((all.w - wide) / 2, all.bottom - high, wide, high)
                upper = all.top(all.h - high)
            }
            if (!o.controls) return Scene(fit(upper, o.ratio), keyboard = keys)
            val top = 44 * dp                               // the app's own buttons, top right
            val wide = (all.w * 0.2f).coerceIn(150 * dp, 270 * dp)
            val margin = max((all.w - upper.h * o.ratio) / 2, wide)
            val picture = fit(Box(margin, 0f, all.w - 2 * margin, upper.h), o.ratio)
            // the panels are as wide as thumbs reach, at the screen's edges
            val panel = min(margin, 330 * dp)
            val left = Box(0f, top, panel, upper.h - top).inset(4 * dp)
            val right = Box(all.w - panel, top, panel, upper.h - top).inset(4 * dp)
            cases += left
            cases += right
            val row = min(36 * dp, left.h * 0.26f)
            // both end at the same height, near the thumbs
            val low = min(left.h - row, panel * 1.25f)
            chip(Kind.PLUG, left.top(row))
            chip(Kind.MODE, right.top(row))
            sides(left.below(left.h - low).inset(4 * dp), right.below(right.h - low).inset(4 * dp))
            return Scene(picture, cases, parts, keys)
        }

        /** What the two thumbs have. */
        private fun sides(left: Box, right: Box) {
            val (first, second) = if (o.swapSides) right to left else left to right
            when {
                !o.paddles -> { stick(first); buttons(second) }
                o.bothPaddles -> { paddle(first, 0); paddle(second, 1) }
                else -> { knob(first, first, 0); button(second, second, 0) }
            }
        }

        private fun stick(area: Box) {
            val s = min(min(area.w, area.h), 240 * dp)
            parts += Part(Kind.STICK, area.middle(s, s), area)
        }

        private fun buttons(area: Box) {
            val s = min(min((area.w - 4 * dp) / 2.25f, area.h * 0.8f), 110 * dp)
            parts += Part(Kind.BUTTONS, area.middle(s * 2.25f, s), area)
        }

        private fun knob(room: Box, reach: Box, n: Int) {
            val s = min(min(room.w, room.h), 220 * dp)
            parts += Part(Kind.KNOB, room.middle(s, s), reach, n)
        }

        private fun button(room: Box, reach: Box, n: Int) {
            val s = min(min(room.w, room.h) * 0.8f, 120 * dp)
            parts += Part(Kind.BUTTON, room.middle(s, s), reach, n)
        }

        /** A whole paddle for one hand: the button over the knob, or beside it. */
        private fun paddle(area: Box, n: Int) {
            if (area.h > area.w * 1.15f) {
                val high = min(area.h * 0.4f, 90 * dp)
                val a = area.top(high)
                val b = area.below(high)
                button(a, a, n); knob(b, b, n)
            } else {
                val wide = min(area.w * 0.38f, 90 * dp)
                val inside = (area.x < 100 * dp)            // the button is the inner one
                val a = if (inside) area.after(area.w - wide) else area.left(wide)
                val b = if (inside) area.left(area.w - wide) else area.after(wide)
                button(a, a, n); knob(b, b, n)
            }
        }

        private fun chip(kind: Kind, r: Box) {
            parts += Part(kind, r.inset(3 * dp), r, label = when {
                kind == Kind.PLUG -> if (o.paddles) "PADDLES" else "JOYSTICK"
                o.paddles -> if (o.bothPaddles) "0 AND 1" else "PADDLE 0"
                else -> if (o.digital) "DIGITAL" else "ANALOG"
            })
        }
    }
}
