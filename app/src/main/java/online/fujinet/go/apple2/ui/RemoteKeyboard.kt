package online.fujinet.go.apple2.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.KeyEvent
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import online.fujinet.go.apple2.core.Native

/** The machine's keyboard under the picture, for a remote or a gamepad: the
 *  arrows go from key to key, OK presses one, Back puts it away. */
@Composable
fun RemoteKeyboard(ui: Ui) = AndroidView({ RemoteKeyboardView(it, ui) }, Modifier.fillMaxSize())

@SuppressLint("ViewConstructor")
private class RemoteKeyboardView(context: Context, private val ui: Ui) : View(context) {
    private val art = ControllerArt()
    private val dp = resources.displayMetrics.density
    private val keys = KeyCaps.parse(Native.keyboard())
    private val hands = KeyHands({ ms, then -> postDelayed(then, ms) }) { keys }
    private val held = IntArray(96)
    private var board = Box(0f, 0f, 0f, 0f)
    /** Return, which is what most menus ask for. */
    private var at = keys.caps.first { it.name == "return" }.index
    private var down = -1

    init { isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false; contentDescription = "Keyboard" }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post { requestFocus() } }
    override fun onDetachedFromWindow() { hands.letGo(); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        board = Layout.remote(w.toFloat(), h.toFloat(), LayoutOptions(keysW = keys.width, keysH = keys.height)).keyboard!!
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> at = keys.beside(at, -1, 0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> at = keys.beside(at, 1, 0)
            KeyEvent.KEYCODE_DPAD_UP -> at = keys.beside(at, 0, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> at = keys.beside(at, 0, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A ->
                if (event.repeatCount == 0) { release(event.eventTime); down = at; hands.down(at, event.eventTime) }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (event.repeatCount == 0) ui.closeAll()
            else -> return super.onKeyDown(code, event)
        }
        invalidate()
        return true
    }

    override fun onKeyUp(code: Int, event: KeyEvent): Boolean = when (code) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A -> { release(event.eventTime); true }
        else -> super.onKeyUp(code, event)
    }

    private fun release(time: Long) { if (down >= 0) hands.up(down, time); down = -1; invalidate() }

    override fun onDraw(canvas: Canvas) {
        Native.keyboardHeld(held)
        art.keyboard(canvas, keys, board, held, dp, at)
        postInvalidateDelayed(100)                          // a press shows for a moment
    }
}
