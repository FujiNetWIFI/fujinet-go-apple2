package online.fujinet.go.apple2.ui

import online.fujinet.go.apple2.Session
import online.fujinet.go.apple2.core.Combo
import online.fujinet.go.apple2.core.Native

/**
 * Fingers on the keyboard's caps. Shift and Control wait for the next key, as
 * the native side has it; so does an Apple key of the //e that is only tapped,
 * and one that is held is held. A held key repeats, as on the //e. Reset does nothing without Control, as on the
 * real keyboard. Main thread.
 */
class KeyHands(private val after: (Long, () -> Unit) -> Unit, private val keys: () -> KeyCaps) {
    private val tapped = HashSet<Int>()
    private val since = HashMap<Int, Long>()
    private val held = IntArray(96)

    private fun Cap.waits(): Boolean { Native.keyboardHeld(held); return held[index] and 2 != 0 || index in tapped }

    fun down(index: Int, time: Long) {
        val cap = keys().at(index)
        since[index] = time
        when {
            cap.kind == Cap.RESET -> reset()
            cap.apple && tapped.remove(index) -> { Native.keyboardPress(index, false); since.remove(index) }
            else -> {
                Native.keyboardPress(index, true)
                if (!cap.apple && !cap.modifier && cap.kind != Cap.LOCK) after(FIRST_MS) { again(index, time) }
            }
        }
    }

    private fun again(index: Int, time: Long) {
        if (since[index] != time) return                    // let go since
        Native.keyboardRepeat(index)
        after(NEXT_MS) { again(index, time) }
    }

    fun up(index: Int, time: Long) {
        val cap = keys().at(index)
        val at = since.remove(index) ?: return
        when {
            cap.kind == Cap.RESET -> Unit
            cap.apple && time - at < TAP_MS -> tapped += index
            else -> {
                Native.keyboardPress(index, false)
                if (!cap.apple && !cap.modifier && cap.kind != Cap.LOCK) letGoOfApples()
            }
        }
    }

    private fun letGoOfApples() { tapped.forEach { Native.keyboardPress(it, false) }; tapped.clear() }

    private fun reset() {
        fun on(vararg names: String) = keys().caps.any { it.name in names && !it.blank && (it.waits() || it.index in since) }
        if (!on("control")) return Session.say("Reset works with Control: tap Control first")
        val open = on("open", "command")
        val closed = on("option")
        letGo()
        val combos = Combo.all()
        val want = if (open) listOf("Reboot") else if (closed) listOf("Self-Test", "Startup Options") else listOf("Reset")
        (combos.firstOrNull { it.name in want } ?: combos.firstOrNull())?.let { Native.comboRun(it.id); Session.say(it.name) }
    }

    fun letGo() {
        tapped.clear()
        since.clear()
        Native.keyboardRelease()
    }

    private companion object { const val TAP_MS = 220L; const val FIRST_MS = 530L; const val NEXT_MS = 67L }
}
