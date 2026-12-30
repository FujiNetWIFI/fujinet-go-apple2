package online.fujinet.go.apple2.core

/** apple2session.h's numbers. */
object Machine {
    const val IIGS = "Apple IIgs"
    const val ENHANCED = "Enhanced Apple //e"
    const val DEFAULT_VIDEO = "Color (Composite Monitor)"

    // the targets that keys and gamepad inputs are given to
    const val LEFT = 0
    const val RIGHT = 1
    const val UP = 2
    const val DOWN = 3
    const val BUTTON0 = 4
    const val BUTTON1 = 5
    const val RESET = 6
    const val POWER = 7
    const val DEBUG_TARGET = 8                          // the desktop's debugger
    const val TARGETS = 17
    const val CCW = 0
    const val CW = 1
    const val PRESS = 2
    const val KNOB = 3
    fun paddle(n: Int, act: Int) = 9 + n * 4 + act
    /** Set by a gamepad's axis, and by no key. */
    fun isKnob(target: Int) = target >= 9 && (target - 9) % 4 == KNOB

    const val DRIVES = 6
    const val SPEED_NORMAL = 1

    /** The picture's width over its height, to leave room for it. */
    fun ratio(tv: Boolean, iigs: Boolean) = if (tv) 4f / 3f else if (iigs) 1.6f else 560f / 384f
}

/** [Native.optionName]'s lists. */
enum class Options(val which: Int) {
    MACHINES(0), VIDEO(1), SPEEDS(2), SLOT3(3), SLOT4(4), SLOT5(5), SLOT6(6), SLOT7(7), MEMORY(8), DRIVES(9);

    val names: List<String> by lazy { generateSequence(0) { it + 1 }.map { Native.optionName(which, it) }.takeWhile { it != null }.map { it!! }.toList() }
}

class Combo(val id: Int, val name: String, val label: String) {
    /** The keys it stands for: "Reboot (Control-Open Apple-Reset)". */
    val keys get() = label.substringAfter('(', "").removeSuffix(")")

    companion object {
        fun all(): List<Combo> = generateSequence(0) { it + 1 }.map { Native.combo(it) }.takeWhile { it != null }
            .map { line -> line!!.split('\t').let { Combo(it[0].toInt(), it[1], it[2]) } }.toList()
    }
}

/** What [Native.controls] fills in. */
class Controls {
    val v = IntArray(7)
    val axes = FloatArray(2)
    fun look() = apply { Native.controls(v, axes) }
    fun same(o: Controls) = v.contentEquals(o.v) && axes.contentEquals(o.axes)

    fun held(target: Int) = v[0] shr target and 1 != 0
    val padGeneration get() = v[1]
    val running get() = v[2] != 0
    val iigs get() = v[3] != 0
    /** FujiNet is on the card. */
    val linked get() = v[4] != 0
    /** The slot of FujiNet's card, 0 for none. */
    val slot get() = v[5]
    val paddles get() = v[6] != 0
}
