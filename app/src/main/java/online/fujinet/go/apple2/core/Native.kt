package online.fujinet.go.apple2.core

import android.view.Surface

/**
 * The native side: the desktop's session layer over AppleWin and KEGS, the
 * display and the audio device (app/src/main/cpp/jni_bridge.cpp, and
 * apple2session.h for what each call means). [create] comes first.
 */
object Native {
    init { System.loadLibrary("apple2") }

    // lifecycle (on the session's worker thread)
    external fun create(configDir: String, dataDir: String): Boolean
    external fun start(): Boolean
    /** What the settings say now: another machine, other cards. */
    external fun restart(): Boolean
    /** The power switch: memory is lost, and FujiNet starts again too. */
    external fun powerCycle()
    external fun stop()
    external fun isRunning(): Boolean
    external fun lastError(): String

    /** The reset key. */
    external fun warmReset()
    /** "id\tname\tlabel" of a key combination that the running machine answers; null past the last. */
    external fun combo(i: Int): String?
    external fun comboRun(id: Int)

    // the machines and their cards
    /** See [Options]; null past the last. */
    external fun optionName(which: Int, i: Int): String?
    external fun iigsMemorySize(i: Int): Int
    external fun iigsSetSpeed(speed: Int)
    external fun iigsSetBorder(on: Boolean)
    external fun iigsMhz(): Double
    /** Null, or what is wrong with the file; "" takes the disk out. */
    external fun iigsSetDisk(drive: Int, path: String): String?
    external fun iigsDisk(drive: Int): String
    external fun romsPath(): String
    external fun sdPath(): String

    // picture and sound
    external fun setSurface(surface: Surface?)
    external fun setSurfaceSize(w: Int, h: Int)
    external fun setDisplayOptions(smooth: Boolean, aspect: Boolean, monitor: Boolean)
    external fun setVisible(on: Boolean)
    external fun report(): String
    /** Draws the IIgs's monitor on the GPU and compares it with the desktop's own arithmetic. */
    external fun checkMonitor(): String
    external fun frameCount(): Long
    /** Width, height, then the pixels. */
    external fun screenshot(): IntArray?
    external fun setVolume(percent: Int)
    /** Over the volume, and not saved: 0 while the app is out of sight. */
    external fun setGain(gain: Float)

    // settings
    external fun getInt(key: String, def: Int): Int
    external fun setInt(key: String, value: Int)
    external fun getStr(key: String, def: String): String
    external fun setStr(key: String, value: String)
    external fun flush()

    // the game port and the IIgs's mouse
    external fun press(target: Int, down: Boolean)
    external fun stick(x: Float, y: Float)
    external fun knob(paddle: Int, value: Float)
    external fun mouse(dx: Int, dy: Int, button: Boolean)
    external fun releaseAll()
    external fun setControllerMode(mode: Int)
    /** See jni_bridge.cpp and [Controls]. */
    external fun controls(out: IntArray, axes: FloatArray)

    // keyboards
    external fun key(keysym: Int, unicode: Int, down: Boolean, ctrl: Boolean, shift: Boolean)
    external fun keysymFromEvdev(code: Int): Int
    external fun keysymName(keysym: Int): String
    /** The keyboard of the machine that runs; see KeyCaps. */
    external fun keyboard(): String
    external fun keyboardPress(cap: Int, down: Boolean)
    /** A held cap types again, but on the IIgs, which does that itself. */
    external fun keyboardRepeat(cap: Int)
    external fun keyboardRelease()
    /** A cap each: bit 0 down, bit 1 latched. */
    external fun keyboardHeld(out: IntArray)

    // bindings
    external fun targetName(target: Int): String?
    external fun bindingKey(target: Int): Int
    external fun bindingButton(target: Int): Int
    external fun bindKey(target: Int, keysym: Int): String
    external fun bindButton(target: Int, button: Int): String
    external fun bindingClear(target: Int)
    external fun bindingsReset()
    external fun padInputName(id: Int): String

    // gamepads
    external fun padAdded(device: Int, name: String, descriptor: String, mapped: Boolean)
    external fun padRemoved(device: Int)
    external fun padButton(device: Int, button: Int, down: Boolean)
    external fun padAxes(device: Int, axes: FloatArray)
    external fun padsRelease()
    external fun padCount(): Int
    external fun padName(i: Int): String
    external fun padAssign(i: Int, port: Int)
    external fun padAssignment(i: Int): Int
    external fun padPort(i: Int): Int
    external fun padEvent(): String
    /** Waits for a button, or for an axis (a paddle's knob). */
    external fun captureBegin(axis: Boolean)
    external fun captureCancel()
    external fun capturePoll(): Int

    /** What a key, a cap or a button asked for: bit 0 reset, bit 1 power. */
    external fun takeSysactions(): Int

    // FujiNet
    external fun fujinetRunning(): Boolean
    external fun fujinetExternal(): Boolean
    external fun fujinetEndpoint(): String
    external fun webUiUrl(): String
    external fun fujinetLog(): String
    external fun fujinetRestart(): Boolean
    external fun fujinetEnded(): Boolean
    external fun validHostPort(text: String): Boolean
}
