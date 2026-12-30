package online.fujinet.go.apple2

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import online.fujinet.go.apple2.core.Native

/**
 * Gamepads and joysticks, as Android reports them, for the native side; which
 * port a pad plays and what its buttons do are decided there, as on the
 * desktop. A device with a gamepad's buttons is "mapped" and its buttons have
 * names; any other joystick (a plain HID adapter) is raw, and its buttons are
 * numbers for Map to bind.
 */
object Pads : InputManager.InputDeviceListener {
    private val pads = HashMap<Int, Boolean>()      // device id -> mapped; main thread
    private var manager: InputManager? = null

    fun start(context: Context) {
        Handler(Looper.getMainLooper()).post {
            if (manager != null) return@post
            manager = (context.getSystemService(Context.INPUT_SERVICE) as InputManager).also {
                it.registerInputDeviceListener(this, null)
                it.inputDeviceIds.forEach(::onInputDeviceAdded)
            }
        }
    }

    fun isPad(device: InputDevice?): Boolean = device != null && !device.isVirtual &&
        (device.supportsSource(InputDevice.SOURCE_GAMEPAD) || device.supportsSource(InputDevice.SOURCE_JOYSTICK)) &&
        // A TV remote or a keyboard may claim to be a gamepad; neither has these.
        (device.hasKeys(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_1).any { it } ||
            device.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_JOYSTICK) != null)

    override fun onInputDeviceAdded(id: Int) {
        val device = InputDevice.getDevice(id) ?: return
        if (id in pads || !isPad(device)) return
        val mapped = device.hasKeys(KeyEvent.KEYCODE_BUTTON_A)[0]
        pads[id] = mapped
        Native.padAdded(id, device.name, device.descriptor, mapped)
    }

    override fun onInputDeviceRemoved(id: Int) {
        if (pads.remove(id) != null) Native.padRemoved(id)
    }

    // A pad's own D-pad mode switch lands here too. Only a new kind matters.
    override fun onInputDeviceChanged(id: Int) {
        if (InputDevice.getDevice(id)?.let(::isPad) == (id in pads)) return
        onInputDeviceRemoved(id)
        onInputDeviceAdded(id)
    }

    fun onKey(event: KeyEvent): Boolean {
        val mapped = pads[event.deviceId] ?: return false
        val button = if (mapped) MAPPED[event.keyCode] else rawButton(event.keyCode)
        if (button == null) return false
        if (event.repeatCount == 0) Native.padButton(event.deviceId, button, event.action == KeyEvent.ACTION_DOWN)
        return true
    }

    private val axes = FloatArray(8)

    fun onMotion(event: MotionEvent): Boolean {
        if (event.deviceId !in pads || !event.isFromSource(InputDevice.SOURCE_CLASS_JOYSTICK) ||
            event.actionMasked != MotionEvent.ACTION_MOVE
        ) return false
        val has = { axis: Int -> event.device?.getMotionRange(axis, event.source) != null }
        axes[0] = event.getAxisValue(MotionEvent.AXIS_X)
        axes[1] = event.getAxisValue(MotionEvent.AXIS_Y)
        axes[2] = event.getAxisValue(MotionEvent.AXIS_Z)
        axes[3] = event.getAxisValue(MotionEvent.AXIS_RZ)
        axes[4] = if (has(MotionEvent.AXIS_LTRIGGER)) event.getAxisValue(MotionEvent.AXIS_LTRIGGER)
        else event.getAxisValue(MotionEvent.AXIS_BRAKE)
        axes[5] = if (has(MotionEvent.AXIS_RTRIGGER)) event.getAxisValue(MotionEvent.AXIS_RTRIGGER)
        else event.getAxisValue(MotionEvent.AXIS_GAS)
        axes[6] = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        axes[7] = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        Native.padAxes(event.deviceId, axes)
        return true
    }

    private fun rawButton(code: Int): Int? = when (code) {
        in KeyEvent.KEYCODE_BUTTON_1..KeyEvent.KEYCODE_BUTTON_16 -> code - KeyEvent.KEYCODE_BUTTON_1
        in KeyEvent.KEYCODE_BUTTON_A..KeyEvent.KEYCODE_BUTTON_MODE -> 16 + code - KeyEvent.KEYCODE_BUTTON_A
        else -> null
    }

    /** Android's names to SDL's numbers (compat/SDL3/SDL.h). L2 and R2 are left
     *  out: the trigger axes speak for them where there are any. */
    private val MAPPED = mapOf(
        KeyEvent.KEYCODE_BUTTON_A to 0, KeyEvent.KEYCODE_BUTTON_B to 1,
        KeyEvent.KEYCODE_BUTTON_X to 2, KeyEvent.KEYCODE_BUTTON_Y to 3,
        KeyEvent.KEYCODE_BUTTON_SELECT to 4, KeyEvent.KEYCODE_BACK to 4,
        KeyEvent.KEYCODE_BUTTON_MODE to 5, KeyEvent.KEYCODE_BUTTON_START to 6,
        KeyEvent.KEYCODE_BUTTON_THUMBL to 7, KeyEvent.KEYCODE_BUTTON_THUMBR to 8,
        KeyEvent.KEYCODE_BUTTON_L1 to 9, KeyEvent.KEYCODE_BUTTON_R1 to 10,
        KeyEvent.KEYCODE_DPAD_UP to 11, KeyEvent.KEYCODE_DPAD_DOWN to 12,
        KeyEvent.KEYCODE_DPAD_LEFT to 13, KeyEvent.KEYCODE_DPAD_RIGHT to 14,
    )
}
