package online.fujinet.go.apple2.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The joystick, the paddles and the keyboards in the desktop app's colors,
 *  which it has from photographs of the real ones. */
class ControllerArt {
    private class Scheme(
        val face: Int, val shade: Int, val wallTop: Int, val wallSide: Int, val floor: Int, val stick: Int, val stickHigh: Int,
        val button: Int, val buttonDown: Int, val frame: Int, val knob: Int, val rib: Int, val index: Int, val ink: Int,
    )
    private val beige = Scheme(0xE6DBBF, 0xCFC3A4, 0x4A4A4E, 0x5C5C60, 0x2A2A2E, 0x1D1D26, 0x444452,
        0xF26A1F, 0xC9500F, 0xB9AC8B, 0x6F6C54, 0x5C5A44, 0xE9E5D0, 0x5A503C)
    private val platinum = Scheme(0xEBE9E1, 0xCFCDC4, 0xBDBBB2, 0xCBC9C0, 0xA9A79E, 0xA6A499, 0xB4B2A7,
        0xF0641C, 0xC54B0D, 0xB6B4AB, 0x8A8878, 0x706E60, 0xF2EFDE, 0x4A4842)
    private var s = beige
    fun platinum(on: Boolean) { s = if (on) platinum else beige }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private fun c(rgb: Int) = 0xFF000000.toInt() or rgb
    private fun solid(rgb: Int): Paint { fill.shader = null; fill.color = c(rgb); return fill }
    private fun stroke(rgb: Int, w: Float): Paint { line.color = c(rgb); line.strokeWidth = w; return line }
    private fun Canvas.round(b: Box, r: Float, p: Paint) = drawRoundRect(b.x, b.y, b.right, b.bottom, r, r, p)

    // A scene's parts are few and stay put: what they are drawn with is made once.
    private val shaders = HashMap<Any, Shader>()
    fun forget() = shaders.clear()
    private fun shaded(b: Box, top: Int, bottom: Int): Paint {
        fill.color = Color.BLACK
        fill.shader = shaders.getOrPut(b to top) { LinearGradient(0f, b.y, 0f, b.bottom, c(top), c(bottom), Shader.TileMode.CLAMP) }
        return fill
    }

    private fun Canvas.label(str: String, b: Box, size: Float, rgb: Int) {
        text.color = c(rgb)
        text.textSize = 100f
        text.textSize = min(size, 100f * b.w / text.measureText(str))
        drawText(str, b.cx, b.cy + text.textSize * 0.36f, text)
    }

    /** The joystick's case, which the parts lie on. */
    fun case(canvas: Canvas, b: Box, dp: Float) {
        canvas.round(b, 9 * dp, shaded(b, s.face, s.shade))
        canvas.round(b.inset(dp / 2), 9 * dp, stroke(s.frame, dp))
    }

    // ---- the stick ----

    private val wall = Path()
    /** The well, a pyramid cut into the case, and the stick at ([x], [y]) of it. */
    fun stick(canvas: Canvas, b: Box, x: Float, y: Float, touched: Boolean, digital: Boolean, dp: Float) = with(canvas) {
        val well = b.inset(b.w * 0.04f)
        val floor = b.middle(b.w * 0.24f, b.h * 0.24f)
        fun side(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, rgb: Int) {
            wall.rewind()
            wall.moveTo(x0, y0); wall.lineTo(x1, y1); wall.lineTo(x2, y2); wall.lineTo(x3, y3); wall.close()
            drawPath(wall, solid(rgb))
        }
        side(well.x, well.y, well.right, well.y, floor.right, floor.y, floor.x, floor.y, s.wallTop)
        side(well.x, well.bottom, well.right, well.bottom, floor.right, floor.bottom, floor.x, floor.bottom, s.wallTop)
        side(well.x, well.y, floor.x, floor.y, floor.x, floor.bottom, well.x, well.bottom, s.wallSide)
        side(well.right, well.y, floor.right, floor.y, floor.right, floor.bottom, well.right, well.bottom, s.wallSide)
        drawRect(floor.x, floor.y, floor.right, floor.bottom, solid(s.floor))
        round(well, 3 * dp, stroke(if (touched) HELD else s.frame, (if (touched) 2.5f else 1.5f) * dp))
        if (digital) for (i in 0 until 8) {                 // the ways it goes
            val a = Math.toRadians(i * 45.0)
            drawCircle(b.cx + (sin(a) * b.w * 0.39f).toFloat(), b.cy - (cos(a) * b.w * 0.39f).toFloat(), 2.5f * dp,
                solid(if (sectorX(i) == x && sectorY(i) == y) HELD else s.stickHigh))
        }
        // the shaft leans the way it is pushed, and the cap is on its end
        val r = b.w * 0.13f
        val cx = b.cx + x * b.w * 0.27f
        val cy = b.cy + y * b.h * 0.27f
        line.strokeCap = Paint.Cap.ROUND
        drawLine(b.cx, b.cy, cx, cy, stroke(s.stick, b.w * 0.11f))
        line.strokeCap = Paint.Cap.BUTT
        val cap = Box(cx - r, cy - r, 2 * r, 2 * r)
        round(cap.copy(y = cap.y + 2 * dp), r * 0.45f, solid(s.floor))
        round(cap, r * 0.45f, solid(s.stick))
        round(cap.inset(r * 0.28f), r * 0.35f, solid(s.stickHigh))
        round(cap, r * 0.45f, stroke(if (touched) HELD else s.stickHigh, 1.5f * dp))
    }

    // ---- buttons ----

    fun button(canvas: Canvas, b: Box, label: String, lit: Boolean, dp: Float) = with(canvas) {
        val r = b.w * 0.1f
        round(b, r, solid(s.frame))
        val hole = b.inset(b.w * 0.06f)
        round(hole, r * 0.8f, solid(0x3A2A1C))
        val deep = b.h * 0.07f
        val face = hole.inset(1.5f * dp).let { it.copy(y = it.y + if (lit) deep * 0.6f else 0f, h = it.h - deep) }
        round(face, r * 0.7f, if (lit) solid(HELD) else shaded(face, s.button, s.buttonDown))
        round(face, r * 0.7f, stroke(if (lit) 0xFFFFFF else s.buttonDown, (if (lit) 2f else 1f) * dp))
        label(label, face, b.h * 0.4f, if (lit) 0x2B0704 else 0xFFF1E4)
    }

    fun buttons(canvas: Canvas, b: Box, first: Boolean, second: Boolean, dp: Float) {
        val (zero, one) = buttonBoxes(b)
        button(canvas, zero, "0", first, dp)
        button(canvas, one, "1", second, dp)
    }

    // ---- a paddle ----

    fun knob(canvas: Canvas, b: Box, value: Float, label: String, touched: Boolean, dp: Float) = with(canvas) {
        val r = b.w / 2 * 0.94f
        // the two ends of its travel
        for (end in listOf(-1f, 1f)) Math.toRadians(knobDegrees(end).toDouble()).let { a ->
            drawLine(b.cx + (sin(a) * r * 0.9f).toFloat(), b.cy - (cos(a) * r * 0.9f).toFloat(),
                b.cx + (sin(a) * r).toFloat(), b.cy - (cos(a) * r).toFloat(), stroke(s.ink, 2 * dp))
        }
        val k = r * 0.86f
        drawCircle(b.cx, b.cy + 3 * dp, k, solid(s.frame))
        drawCircle(b.cx, b.cy, k, solid(s.knob))
        val turned = knobDegrees(value)
        for (i in 0 until 36) {
            val a = Math.toRadians(turned + i * 10.0)
            drawLine(b.cx + (sin(a) * k * 0.84f).toFloat(), b.cy - (cos(a) * k * 0.84f).toFloat(),
                b.cx + (sin(a) * k).toFloat(), b.cy - (cos(a) * k).toFloat(), stroke(s.rib, k * 0.07f))
        }
        drawCircle(b.cx, b.cy, k * 0.8f, stroke(s.rib, 1.5f * dp))
        if (touched) drawCircle(b.cx, b.cy, k, stroke(HELD, 3 * dp))
        val a = Math.toRadians(turned.toDouble())
        line.strokeCap = Paint.Cap.ROUND
        drawLine(b.cx + (sin(a) * k * 0.4f).toFloat(), b.cy - (cos(a) * k * 0.4f).toFloat(),
            b.cx + (sin(a) * k * 0.74f).toFloat(), b.cy - (cos(a) * k * 0.74f).toFloat(), stroke(s.index, k * 0.09f))
        line.strokeCap = Paint.Cap.BUTT
        label(label, b.middle(k * 0.6f, k * 0.6f), k * 0.36f, s.index)
    }

    /** One of the app's own two switches. */
    fun chip(canvas: Canvas, p: Part, lit: Boolean, dp: Float) = with(canvas) {
        val b = p.box.copy(y = p.box.y + if (lit) dp else 0f, h = min(p.box.h, 34 * dp))
            .let { it.copy(y = it.y + (p.box.h - it.h) / 2) }
        round(b, 5 * dp, solid(if (lit) HELD else 0xD9D6CB))
        round(b, 5 * dp, stroke(0x8C8A80, dp))
        label(p.label, b.inset(6 * dp), 12 * dp, 0x3A3A3C)
    }

    // ---- a keyboard ----

    private val leaf = Path()
    private val body = Path()
    private val apple = Path().apply {
        addOval(-0.71f, -0.4f, 0.17f, 0.52f, Path.Direction.CW)
        body.addOval(-0.17f, -0.4f, 0.71f, 0.52f, Path.Direction.CW)
        op(body, Path.Op.UNION)
        body.rewind(); body.addCircle(0.76f, -0.02f, 0.2f, Path.Direction.CW)
        op(body, Path.Op.DIFFERENCE)
        leaf.moveTo(0.04f, -0.42f); leaf.quadTo(0.12f, -0.95f, 0.52f, -0.82f); leaf.quadTo(0.36f, -0.44f, 0.04f, -0.42f)
        op(leaf, Path.Op.UNION)
    }
    private fun Canvas.apple(x: Float, y: Float, size: Float, solid: Boolean, rgb: Int) {
        val n = save()
        translate(x, y); scale(size, size)
        drawPath(apple, if (solid) solid(rgb) else stroke(rgb, 0.15f))
        restoreToCount(n)
    }

    /** A cap's box on the screen. */
    fun place(keys: KeyCaps, area: Box, cap: Box): Box {
        val kx = area.w / keys.width
        val ky = area.h / keys.height
        return Box(area.x + cap.x * kx, area.y + cap.y * ky, cap.w * kx, cap.h * ky)
    }

    /** [held] has a cap each: bit 0 down, bit 1 latched. [chosen] is where a remote is. */
    fun keyboard(canvas: Canvas, keys: KeyCaps, outer: Box, held: IntArray, dp: Float, chosen: Int = -1) = with(canvas) {
        drawRect(outer.x, outer.y, outer.right, outer.bottom, solid(0xCFCDC4))
        drawLine(outer.x, outer.y, outer.right, outer.y, stroke(0x9A988F, dp))
        val area = keyArea(outer, dp)
        for (cap in keys.caps) {
            if (cap.blank) continue
            val on = held.getOrElse(cap.index) { 0 }
            val b = place(keys, area, cap.box)
            val down = on and 1 != 0
            val lit = on != 0
            val r = min(b.w, b.h) * 0.13f
            val deep = min(3 * dp, b.h * 0.09f)
            val top = b.copy(y = b.y + if (down) deep * 0.6f else 0f, h = b.h - deep)
            val face = when {
                lit -> HELD
                cap.kind == Cap.RESET -> 0xF4F3EE
                cap.kind == 0 || cap.kind == Cap.SPACE -> 0xE4E2DA
                else -> 0xCCCABF
            }
            val notch = cap.notchW * area.w / keys.width
            if (notch > 0) {                                // return, whose lower part is wider
                val lower = cap.notchH * area.h / keys.height
                round(Box(b.x + notch, top.y + dp, b.w - notch, top.h), r, solid(0x9C9A90))
                round(Box(b.x, b.y + lower + dp, b.w, b.h - lower), r, solid(0x9C9A90))
                round(Box(b.x + notch, top.y, b.w - notch, top.h), r, solid(face))
                round(Box(b.x, top.y + lower, b.w, top.h - lower), r, solid(face))
            } else {
                round(b.below(deep), r, solid(if (lit) 0x8E3A2F else 0x9C9A90))
                round(top, r, solid(face))
            }
            legend(cap, if (notch > 0) Box(b.x + notch, top.y, b.w - notch, top.h) else top, if (lit) 0x2B0704 else 0x2B2B2D, dp)
            if (cap.index == chosen) round(b.inset(-1.5f * dp), r + dp, stroke(0xE8372E, 3 * dp))
        }
    }

    private fun Canvas.legend(cap: Cap, b: Box, ink: Int, dp: Float) {
        val inner = b.inset(min(4 * dp, b.w * 0.08f))
        val unit = min(b.h, 52 * dp)
        when {
            cap.kind == Cap.SPACE -> Unit
            cap.name == "open" -> apple(b.cx, b.cy + unit * 0.04f, unit * 0.27f, false, ink)
            cap.apple -> { apple(b.x + b.w * 0.27f, b.cy + unit * 0.04f, unit * 0.2f, true, ink); label("option", b.after(b.w * 0.46f).inset(2 * dp), unit * 0.3f, ink) }
            cap.name == "command" -> { apple(b.x + b.w * 0.3f, b.cy + unit * 0.04f, unit * 0.2f, false, ink); label("⌘", b.after(b.w * 0.5f).inset(2 * dp), unit * 0.4f, ink) }
            cap.shifted.isNotEmpty() -> {
                label(cap.shifted, inner.top(inner.h / 2), unit * 0.34f, ink)
                label(cap.legend, inner.below(inner.h / 2), unit * 0.36f, ink)
            }
            cap.legend.length == 1 -> label(cap.legend, inner, unit * 0.46f, ink)
            ' ' in cap.legend && b.w < b.h * 1.6f -> {
                label(cap.legend.substringBefore(' '), inner.top(inner.h / 2), unit * 0.26f, ink)
                label(cap.legend.substringAfter(' '), inner.below(inner.h / 2), unit * 0.26f, ink)
            }
            else -> label(cap.legend, inner, unit * 0.3f, ink)
        }
    }

    /** The key or button a control has, over it. */
    fun tag(canvas: Canvas, x: Float, y: Float, str: String, dp: Float, widest: Float) {
        text.textSize = 10 * dp
        val w = min(text.measureText(str) + 8 * dp, widest)
        fill.shader = null
        fill.color = 0xD0000000.toInt()
        val b = Box(x - w / 2, y - 7.5f * dp, w, 15 * dp)
        canvas.round(b, 5 * dp, fill)
        canvas.label(str, Box(b.x + 3 * dp, b.y, b.w - 6 * dp, b.h), 10 * dp, 0xFFFFFF)
    }

    companion object {
        private const val HELD = 0xFF7A6B
        /** The keys' part of a keyboard's panel. */
        fun keyArea(outer: Box, dp: Float) = outer.inset(4 * dp)
    }
}
