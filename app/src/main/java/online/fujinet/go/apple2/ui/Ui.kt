package online.fujinet.go.apple2.ui

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import online.fujinet.go.apple2.Flag
import online.fujinet.go.apple2.Keys
import online.fujinet.go.apple2.Prefs
import online.fujinet.go.apple2.core.Machine
import online.fujinet.go.apple2.core.Native

enum class Screen { MENU, DISKS, ROMS, SETTINGS, MAPPING, KEYBOARD, WEB, LOG, HELP, ABOUT }

/** What is on the screen over the machine. */
class Ui(
    val tv: Boolean,
    val touch: Boolean,
    val importRoms: () -> Unit,
    val importToSd: () -> Unit,
    /** Picks an image for a drive of the IIgs's. */
    val openDisk: (Int) -> Unit,
    val export: (File) -> Unit,
    val shutdown: () -> Unit,
) {
    private val stack = mutableStateListOf<Screen>()
    val screen: Screen? get() = stack.lastOrNull()
    /** Keys and pads belong to the machine. */
    val gaming get() = stack.isEmpty()

    /** The Help topic to open at. */
    var helpTopic by mutableStateOf("")

    fun open(s: Screen, topic: String = "") {
        if (gaming) { Native.releaseAll(); Native.padsRelease() }
        if (s == Screen.HELP) helpTopic = topic
        stack.remove(s)
        stack += s
    }

    fun close() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex); stopMapping() }
    fun closeAll() { stack.clear(); stopMapping() }

    // ---- the touch controls ----

    /** The picture, and where it is in the window. */
    var picture = Box(0f, 0f, 0f, 0f)
    fun onPicture(x: Float, y: Float) = picture.contains(x, y)
    /** What fits is for the screen as it is held now. */
    var upright by mutableStateOf(true)
    var bothFit = true

    fun shown(what: List<Flag>) = what[if (upright) 0 else 1].on

    /** The keyboard or the controls, there or not. Where only one fits, the other goes. */
    fun flip(what: List<Flag>) {
        val i = if (upright) 0 else 1
        val on = !shown(what) || (what === Prefs.controls && !bothFit && shown(Prefs.keyboard))
        what[i].on = on
        val other = if (what === Prefs.controls) Prefs.keyboard else Prefs.controls
        if (on && !bothFit) other[i].on = false
    }

    // ---- Map: a control waits for a key or a button ----
    var target by mutableIntStateOf(-1)
        private set
    var mapNote by mutableStateOf("")
    val capturing get() = target >= 0

    fun capture(t: Int) {
        target = t
        mapNote = if (Machine.isKnob(t)) "Move the gamepad stick or trigger for ${Native.targetName(t)}"
            else "Press a key or a gamepad button for ${Native.targetName(t)}"
        Native.captureBegin(Machine.isKnob(t))
    }

    fun stopMapping() {
        if (target >= 0) Native.captureCancel()
        target = -1
    }

    fun captureKey(e: KeyEvent): Boolean {
        val sym = Keys.keysym(e)
        if (e.action != KeyEvent.ACTION_DOWN || e.repeatCount > 0) return true
        if (e.keyCode == KeyEvent.KEYCODE_BACK || sym == Keys.ESCAPE) { mapNote = ""; stopMapping(); return true }
        if (sym == 0 || Machine.isKnob(target)) return false
        val t = target
        val stolen = Native.bindKey(t, sym)
        if (Native.bindingKey(t) != sym) { mapNote = "That key belongs to the app or is an Apple key: it cannot be mapped"; return true }
        bound(t, Native.keysymName(sym), stolen)
        return true
    }

    fun pollCapture() {
        if (target < 0) return
        val input = Native.capturePoll()
        if (input == -2) return
        val t = target
        bound(t, Native.padInputName(input), Native.bindButton(t, input))
    }

    private fun bound(t: Int, what: String, stolen: String) {
        mapNote = "${Native.targetName(t)} is now $what" + if (stolen.isEmpty()) "" else " (taken from $stolen)"
        stopMapping()
    }
}
