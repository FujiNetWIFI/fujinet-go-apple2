package online.fujinet.go.apple2

import android.view.InputDevice
import android.view.KeyEvent
import online.fujinet.go.apple2.core.Native

/** Hardware keys as the session takes them: a keysym for the keys with names,
 *  and the character that the user's own layout gives for the rest. */
object Keys {
    const val ESCAPE = 0xff1b
    const val RETURN = 0xff0d
    private const val LEFT = 0xff51
    private const val UP = 0xff52
    private const val RIGHT = 0xff53
    private const val DOWN = 0xff54

    fun isKeyboard(e: KeyEvent): Boolean {
        val d = e.device ?: return true       // injected
        return d.isVirtual || d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC || d.supportsSource(InputDevice.SOURCE_KEYBOARD)
    }

    fun keysym(e: KeyEvent): Int = named(e.keyCode)
        ?: e.getUnicodeChar(0).takeIf { it in 0x20..0x7e }
        ?: if (e.scanCode != 0) Native.keysymFromEvdev(e.scanCode) else 0

    private fun named(k: Int): Int? = when (k) {
        KeyEvent.KEYCODE_DPAD_UP -> UP
        KeyEvent.KEYCODE_DPAD_DOWN -> DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> RIGHT
        KeyEvent.KEYCODE_ESCAPE -> ESCAPE
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> RETURN
        KeyEvent.KEYCODE_DEL -> 0xff08
        KeyEvent.KEYCODE_FORWARD_DEL -> 0xffff
        KeyEvent.KEYCODE_TAB -> 0xff09
        KeyEvent.KEYCODE_SHIFT_LEFT -> 0xffe1
        KeyEvent.KEYCODE_SHIFT_RIGHT -> 0xffe2
        KeyEvent.KEYCODE_CTRL_LEFT -> 0xffe3
        KeyEvent.KEYCODE_CTRL_RIGHT -> 0xffe4
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_META_LEFT -> 0xffe9
        KeyEvent.KEYCODE_ALT_RIGHT, KeyEvent.KEYCODE_META_RIGHT -> 0xffea
        KeyEvent.KEYCODE_NUMPAD_ENTER -> 0xff8d
        KeyEvent.KEYCODE_NUMPAD_DOT -> 0xffae
        KeyEvent.KEYCODE_NUMPAD_ADD -> 0xffab
        KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> 0xffad
        KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> 0xffaa
        KeyEvent.KEYCODE_NUMPAD_DIVIDE -> 0xffaf
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> 0xffbe + k - KeyEvent.KEYCODE_F1
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> 0xffb0 + k - KeyEvent.KEYCODE_NUMPAD_0
        else -> null
    }

    private const val PLAIN = (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_MASK or KeyEvent.META_META_MASK or KeyEvent.META_CAPS_LOCK_ON).inv()

    /** The character a key types, or 0. Alt is an Apple key here and types
     *  nothing of its own, and Caps Lock is the machine's, not Android's. */
    fun unicode(e: KeyEvent): Int {
        val c = e.getUnicodeChar(e.metaState and PLAIN)
        if (c !in 0x20..0x7e) return 0
        return if (c in 0x61..0x7a && !e.isCtrlPressed && Native.getInt("caps_lock", 1) != 0) c - 0x20 else c
    }
}
