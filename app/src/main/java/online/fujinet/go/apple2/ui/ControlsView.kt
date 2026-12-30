package online.fujinet.go.apple2.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import online.fujinet.go.apple2.MouseMover
import online.fujinet.go.apple2.Trackpad
import online.fujinet.go.apple2.core.Controls
import online.fujinet.go.apple2.core.Machine
import online.fujinet.go.apple2.core.Native

/**
 * The touch controls. A plain View, not Compose: touches come here unbuffered,
 * straight from the event to the machine, and any number of fingers each hold
 * their own part.
 *
 * It also shows what every other source holds (a gamepad, a keyboard), as the
 * desktop's Controllers window does.
 */
@SuppressLint("ViewConstructor")
class ControlsView(context: Context) : View(context), Choreographer.FrameCallback {
    private val art = ControllerArt()
    private val dp = resources.displayMetrics.density

    var scene = Scene(Box(0f, 0f, 0f, 0f))
        set(value) { if (field != value) { releaseAll(); art.forget(); field = value; fitTrackpad(); invalidate() } }
    /** The machine's keyboard, laid out as the scene has it. */
    var keys = KeyCaps(emptyList(), 1f, 1f)
        set(value) { if (field != value) { releaseAll(); field = value; invalidate() } }
    var haptics = true
    var keyHaptics = true
    var digital = false
    var platinum = false
        set(value) { if (field != value) { field = value; art.platinum(value); art.forget(); invalidate() } }
    var showBindings = false
        set(value) { if (field != value) { field = value; invalidate() } }
    var trackpad = true
    var onPlug: () -> Unit = {}
    var onMode: () -> Unit = {}

    private class Hold(val part: Part?, val cap: Int, var x: Float, var y: Float) {
        val fromX = x
        val fromY = y
        var bits = 0
        var sector = -1
    }
    private val holds = HashMap<Int, Hold>()
    private val pointing = HashSet<Int>()
    private val hands = KeyHands({ ms, then -> postDelayed(then, ms) }) { keys }
    private val pad = Trackpad(MouseMover()) { ms, then -> postDelayed(then, ms) }

    private var now = Controls()
    private var next = Controls()
    private var caps = IntArray(96)
    private var nextCaps = IntArray(96)

    init { contentDescription = "Controls" }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Choreographer.getInstance().postFrameCallback(this) }
    override fun onDetachedFromWindow() {
        releaseAll()
        Choreographer.getInstance().removeFrameCallback(this)
        super.onDetachedFromWindow()
    }

    override fun doFrame(frameTimeNanos: Long) {
        Choreographer.getInstance().postFrameCallback(this)
        next.look()
        var change = !next.same(now)
        if (change) now = next.also { next = now }
        if (scene.keyboard != null) {
            Native.keyboardHeld(nextCaps)
            if (!nextCaps.contentEquals(caps)) { caps = nextCaps.also { nextCaps = caps }; change = true }
        }
        if (change && (scene.parts.isNotEmpty() || scene.keyboard != null)) invalidate()
    }

    /** The pointer keeps up with the finger: 640 by 200 of its counts are the picture. */
    private fun fitTrackpad() {
        val p = scene.picture
        if (p.w <= 0 || p.h <= 0) return
        pad.scaleX = 640 / p.w
        pad.scaleY = 200 / p.h
        pad.slop = 12 * dp
    }

    // ---- touch ---------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) { letGoOfFingers(); requestUnbufferedDispatch(e) }
                val i = e.actionIndex
                down(e.getPointerId(i), e.getX(i), e.getY(i), e.eventTime)
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                val id = e.getPointerId(i)
                if (id in pointing) pad.move(id, e.getX(i), e.getY(i)) else holds[id]?.let { move(it, e.getX(i), e.getY(i)) }
            }
            // where a finger lifts is not a movement: it rolls as it goes
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val id = e.getPointerId(e.actionIndex)
                if (pointing.remove(id)) pad.up(id, e.eventTime) else holds.remove(id)?.let { up(it, true, e.eventTime) }
            }
            MotionEvent.ACTION_CANCEL -> releaseAll()
        }
        return true
    }

    private fun down(id: Int, x: Float, y: Float, time: Long) {
        val board = scene.keyboard
        if (board != null && board.contains(x, y)) {
            val area = ControllerArt.keyArea(board, dp)
            val cap = keys.hit((x - area.x) / area.w * keys.width, (y - area.y) / area.h * keys.height)
            if (cap < 0) return
            holds[id] = Hold(null, cap, x, y)
            hands.down(cap, time)
            if (keyHaptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            return
        }
        val p = scene.parts.getOrNull(scene.hit(x, y))
        if (p == null) {
            if (trackpad && now.iigs && scene.picture.contains(x, y)) { pointing += id; pad.down(id, x, y, time) }
            return
        }
        // a second finger on the same stick or knob changes nothing
        if ((p.kind == Kind.STICK || p.kind == Kind.KNOB) && holds.values.any { it.part === p }) return
        val h = Hold(p, -1, x, y)
        holds[id] = h
        when (p.kind) {
            Kind.STICK -> { if (digital) move(h, x, y) else buzz() }
            Kind.BUTTONS -> move(h, x, y)
            Kind.BUTTON -> { Native.press(Machine.paddle(p.paddle, Machine.PRESS), true); buzz() }
            Kind.KNOB, Kind.PLUG, Kind.MODE -> buzz()
        }
        invalidate()
    }

    private fun move(h: Hold, x: Float, y: Float) {
        val p = h.part ?: return
        val b = p.box
        when (p.kind) {
            Kind.STICK -> if (digital) {
                val s = sector(x - b.cx, y - b.cy, b.w / 2, h.sector)
                if (s == h.sector && h.bits != 0) return
                if (s >= 0 && s != h.sector) buzz()
                h.sector = s
                h.bits = 1
                Native.stick(if (s < 0) 0f else sectorX(s), if (s < 0) 0f else sectorY(s))
            } else analog(x - h.fromX, y - h.fromY, b.w * TRAVEL).let { Native.stick(it.first, it.second) }
            Kind.BUTTONS -> {
                val bits = buttonBits(x, b, h.bits)
                if (bits == h.bits) return
                if (bits and h.bits.inv() != 0) buzz()
                h.bits = bits
                sendButtons()
            }
            Kind.KNOB -> {
                val by = knobTurn(h.x - b.cx, h.y - b.cy, x - h.x, y - h.y, b.w / 2)
                h.x = x
                h.y = y
                if (by != 0f) Native.knob(p.paddle, (Controls().look().axes[p.paddle] + by).coerceIn(-1f, 1f))
            }
            Kind.BUTTON, Kind.PLUG, Kind.MODE -> Unit
        }
    }

    private fun up(h: Hold, lifted: Boolean, time: Long) {
        val p = h.part
        if (p == null) { hands.up(h.cap, time); return }
        when (p.kind) {
            Kind.STICK -> Native.stick(0f, 0f)
            Kind.BUTTONS -> sendButtons()
            Kind.BUTTON -> if (holds.values.none { it.part === p }) Native.press(Machine.paddle(p.paddle, Machine.PRESS), false)
            Kind.PLUG -> if (lifted) onPlug()
            Kind.MODE -> if (lifted) onMode()
            Kind.KNOB -> Unit
        }
        invalidate()
    }

    /** Every finger's part of the two buttons at once. */
    private fun sendButtons() {
        val bits = holds.values.fold(0) { all, h -> if (h.part?.kind == Kind.BUTTONS) all or h.bits else all }
        Native.press(Machine.BUTTON0, bits and 1 != 0)
        Native.press(Machine.BUTTON1, bits and 2 != 0)
    }

    /** What fingers hold; a key that waits for the next goes on waiting. */
    private fun letGoOfFingers() {
        val all = holds.values.toList()
        holds.clear()
        all.forEach { up(it, false, Long.MAX_VALUE) }
        if (pointing.isNotEmpty()) { pointing.clear(); pad.letGo() }
    }

    fun releaseAll() {
        letGoOfFingers()
        hands.letGo()
    }

    private fun buzz() { if (haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }

    // ---- drawing ----------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        for (b in scene.cases) art.case(canvas, b, dp)
        for (p in scene.parts) {
            val touched = holds.values.any { it.part === p }
            when (p.kind) {
                Kind.STICK -> art.stick(canvas, p.box, now.axes[0], now.axes[1], touched, digital, dp)
                Kind.BUTTONS -> art.buttons(canvas, p.box, now.held(Machine.BUTTON0), now.held(Machine.BUTTON1), dp)
                Kind.KNOB -> art.knob(canvas, p.box, now.axes[p.paddle], "${p.paddle}", touched, dp)
                Kind.BUTTON -> art.button(canvas, p.box, "${p.paddle}", now.held(Machine.paddle(p.paddle, Machine.PRESS)), dp)
                Kind.PLUG, Kind.MODE -> art.chip(canvas, p, touched, dp)
            }
        }
        scene.keyboard?.let { art.keyboard(canvas, keys, it, caps, dp) }
        if (showBindings) scene.parts.forEach { tags(canvas, it) }
    }

    private fun tags(canvas: Canvas, p: Part) {
        fun tag(target: Int, x: Float, y: Float, widest: Float) {
            val names = bindingNames(target)
            if (names.isNotEmpty()) art.tag(canvas, x, y, names.joinToString(" / ").replace("Keypad ", "KP "), dp, widest)
        }
        val b = p.box
        when (p.kind) {
            Kind.STICK -> {
                tag(Machine.UP, b.cx, b.y + 14 * dp, b.w)
                tag(Machine.DOWN, b.cx, b.bottom - 14 * dp, b.w)
                tag(Machine.LEFT, b.x + b.w * 0.2f, b.cy, b.w * 0.4f)
                tag(Machine.RIGHT, b.right - b.w * 0.2f, b.cy, b.w * 0.4f)
            }
            Kind.BUTTONS -> buttonBoxes(b).let { (zero, one) ->
                tag(Machine.BUTTON0, zero.cx, zero.bottom - 12 * dp, zero.w)
                tag(Machine.BUTTON1, one.cx, one.bottom - 12 * dp, one.w)
            }
            Kind.KNOB -> {
                tag(Machine.paddle(p.paddle, Machine.CCW), b.x + b.w * 0.25f, b.bottom - 8 * dp, b.w * 0.5f)
                tag(Machine.paddle(p.paddle, Machine.CW), b.right - b.w * 0.25f, b.bottom - 8 * dp, b.w * 0.5f)
            }
            Kind.BUTTON -> tag(Machine.paddle(p.paddle, Machine.PRESS), b.cx, b.bottom - 12 * dp, b.w)
            Kind.PLUG, Kind.MODE -> Unit
        }
    }

    private companion object {
        /** From the middle to the stop, of the well's width. */
        const val TRAVEL = 0.3f
    }
}

/** The key and the gamepad input that a control has. */
fun bindingNames(target: Int): List<String> {
    val key = Native.bindingKey(target)
    val input = Native.bindingButton(target)
    return listOfNotNull(if (key != 0) Native.keysymName(key) else null, if (input >= 0) Native.padInputName(input) else null)
}
