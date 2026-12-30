package online.fujinet.go.apple2

import android.view.MotionEvent
import online.fujinet.go.apple2.core.Native

/** The IIgs's mouse. It moves in whole counts, and what is left of a movement
 *  waits for the next. Main thread. */
class MouseMover(private val send: (Int, Int, Boolean) -> Unit = Native::mouse) {
    private var restX = 0f
    private var restY = 0f
    var button = false
        private set

    fun move(dx: Float, dy: Float) {
        restX += dx
        restY += dy
        val x = restX.toInt()
        val y = restY.toInt()
        if (x == 0 && y == 0) return
        restX -= x
        restY -= y
        send(x, y, button)
    }

    fun press(down: Boolean) { if (down != button) { button = down; send(0, 0, down) } }
    fun letGo() { restX = 0f; restY = 0f; press(false) }
}

/** A captured mouse, which plays the IIgs's own. */
class Mouse {
    private val mover = MouseMover()

    fun onEvent(e: MotionEvent): Boolean {
        var dx = e.x
        var dy = e.y
        for (i in 0 until e.historySize) { dx += e.getHistoricalX(i); dy += e.getHistoricalY(i) }
        mover.move(dx, dy)
        mover.press(e.buttonState and (MotionEvent.BUTTON_PRIMARY or MotionEvent.BUTTON_SECONDARY) != 0)
        return true
    }

    fun letGo() = mover.letGo()
}

/**
 * The picture as a trackpad for the IIgs's mouse: a finger moves the pointer
 * by as much as it goes, a tap clicks, and a tap followed at once by a touch
 * holds the button, to drag. A second finger holds the button too.
 */
class Trackpad(private val mover: MouseMover, private val after: (Long, () -> Unit) -> Unit) {
    private var finger = -1
    private var second = -1
    private var x = 0f
    private var y = 0f
    private var far = 0f
    private var downAt = 0L
    private var tapAt = Long.MIN_VALUE / 2
    private var clicks = 0

    /** Counts to a pixel, across and down. */
    var scaleX = 1f
    var scaleY = 1f
    /** What a finger may move and still tap, in pixels. */
    var slop = 20f

    fun down(id: Int, px: Float, py: Float, time: Long) {
        if (finger >= 0) { if (second < 0) { second = id; mover.press(true) }; return }
        finger = id
        x = px; y = py; far = 0f; downAt = time
        if (time - tapAt < AGAIN_MS) { clicks++; mover.press(false); mover.press(true) }
    }

    fun move(id: Int, px: Float, py: Float) {
        if (id != finger) return
        val dx = px - x
        val dy = py - y
        far += kotlin.math.hypot(dx, dy)
        x = px; y = py
        mover.move(dx * scaleX, dy * scaleY)
    }

    fun up(id: Int, time: Long) {
        if (id == second) { second = -1; mover.press(false); far = Float.MAX_VALUE; return }
        if (id != finger) return
        finger = -1
        val tap = time - downAt < TAP_MS && far < slop
        if (tap && second < 0) {
            // held long enough for the machine to see it, a frame or two
            mover.press(true)
            val mine = ++clicks
            after(CLICK_MS) { if (clicks == mine) mover.press(false) }
            tapAt = time
        } else if (second < 0) mover.press(false)
    }

    fun letGo() { finger = -1; second = -1; clicks++; mover.letGo() }

    companion object {
        const val TAP_MS = 220L
        const val AGAIN_MS = 250L
        const val CLICK_MS = 60L
    }
}
