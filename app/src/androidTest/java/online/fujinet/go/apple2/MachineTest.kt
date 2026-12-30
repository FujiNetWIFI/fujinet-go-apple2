package online.fujinet.go.apple2

import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.HttpURLConnection
import java.net.URL
import online.fujinet.go.apple2.core.Controls
import online.fujinet.go.apple2.core.Machine
import online.fujinet.go.apple2.core.Native
import online.fujinet.go.apple2.ui.ControlsView
import online.fujinet.go.apple2.ui.Kind
import online.fujinet.go.apple2.ui.buttonBoxes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Fingers and keys, all the way to the machine. The device must have ROMs imported. */
@RunWith(AndroidJUnit4::class)
class MachineTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var view: ControlsView
    // a TV has no touch controls, whatever it says about its screen
    private val touch = !inst.targetContext.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    @Before fun start() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("an answer") { Session.state.value.let { it == Session.State.RUNNING || it == Session.State.NO_ROMS || it == Session.State.FAILED } }
        assumeTrue("ROMs are on the device", Session.state.value != Session.State.NO_ROMS)
        assertEquals(Session.State.RUNNING, Session.state.value)
        inst.runOnMainSync { (Prefs.controls + Prefs.keyboard).forEach { it.on = true }; Prefs.digital.on = false; Prefs.bothPaddles.on = true; Native.setControllerMode(0); Session.changed() }
        machine(Machine.ENHANCED)
        if (touch) waitFor("a controls view") {
            var found: ControlsView? = null
            scenario.onActivity { found = find(it.window.decorView) }
            found?.let { view = it }
            found != null && found!!.scene.parts.any { it.kind == Kind.STICK } && found!!.scene.keyboard != null
        }
    }

    @After fun end() {
        if (Session.ready) inst.runOnMainSync { Native.setControllerMode(0); Session.changed() }
        scenario.close()
    }

    private fun find(v: View): ControlsView? = when (v) {
        is ControlsView -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
        else -> null
    }

    private fun waitFor(what: String, seconds: Int = 40, ok: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!ok()) { assertTrue("no $what", SystemClock.uptimeMillis() < end); SystemClock.sleep(20) }
    }

    private fun state() = Controls().look()
    private fun held(target: Int) = state().held(target)
    /** The picture has something on it, and has had for a while. */
    private fun picture(least: Int = 2000): Int = Native.screenshot()?.let { p -> val back = p[p.size - 1]; if (p.count { it != back } < least) 0 else p.contentHashCode() } ?: 0

    private fun machine(name: String) {
        Native.setStr("machine", name)
        Session.restart()
        waitFor("restart") { Session.state.value != Session.State.RUNNING }
        config(name)
    }

    /** CONFIG has its list of hosts: the arrow keys change the picture. */
    private fun config(name: String) {
        waitFor("$name running") { Session.state.value == Session.State.RUNNING }
        waitFor("$name's FujiNet") { state().linked }
        waitFor("$name's CONFIG", 60) {
            val before = picture()
            if (before == 0) return@waitFor false
            tap(KeyEvent.KEYCODE_DPAD_DOWN)
            SystemClock.sleep(300)
            val moved = picture()
            tap(KeyEvent.KEYCODE_DPAD_UP)
            SystemClock.sleep(300)
            moved != 0 && moved != before && picture() == before
        }
    }

    private fun tap(code: Int) { inst.sendKeySync(KeyEvent(KeyEvent.ACTION_DOWN, code)); SystemClock.sleep(60); inst.sendKeySync(KeyEvent(KeyEvent.ACTION_UP, code)) }

    // ---- fingers ----
    private val fingers = sortedMapOf<Int, Pair<Float, Float>>()
    private var downAt = 0L

    private fun send(action: Int) {
        val ids = fingers.keys.toList()
        val at = IntArray(2)
        inst.runOnMainSync { view.getLocationOnScreen(at) }
        val props = ids.map { PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
        val coords = ids.map { i -> PointerCoords().apply { x = fingers[i]!!.first + at[0]; y = fingers[i]!!.second + at[1]; pressure = 1f; size = 1f } }.toTypedArray()
        val e = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, ids.size, props, coords, 0, 0, 1f, 1f, 0, 0,
            android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
        inst.sendPointerSync(e)
        e.recycle()
    }
    private fun index(id: Int) = fingers.keys.indexOf(id) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
    private fun down(id: Int, x: Float, y: Float) {
        if (fingers.isEmpty()) downAt = SystemClock.uptimeMillis()
        fingers[id] = x to y
        send(if (fingers.size == 1) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN or index(id))
    }
    private fun move(id: Int, x: Float, y: Float) { fingers[id] = x to y; send(MotionEvent.ACTION_MOVE) }
    private fun up(id: Int) {
        send(if (fingers.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP or index(id))
        fingers.remove(id)
    }
    private fun part(kind: Kind, paddle: Int = 0) = view.scene.parts.first { it.kind == kind && it.paddle == paddle }

    private fun cap(name: String): Pair<Float, Float> {
        val board = view.scene.keyboard!!
        val area = online.fujinet.go.apple2.ui.ControllerArt.keyArea(board, view.resources.displayMetrics.density)
        val b = view.keys.caps.first { it.name == name }.box
        return area.x + b.cx * area.w / view.keys.width to area.y + b.cy * area.h / view.keys.height
    }
    private fun press(name: String, ms: Long = 60) { cap(name).let { (x, y) -> down(5, x, y) }; SystemClock.sleep(ms); up(5) }
    private fun lit(name: String): Int { val held = IntArray(96); Native.keyboardHeld(held); return held[view.keys.caps.first { it.name == name }.index] }

    @Test fun theStickIsAnalogAndTheButtonsAreTwo() {
        assumeTrue(touch)
        val b = part(Kind.STICK).box
        down(0, b.cx + 20, b.cy - 10)
        assertEquals("a touch alone moves nothing", 0f, state().axes[0], 0.01f)
        move(0, b.cx + 20 + b.w * 0.15f, b.cy - 10)
        assertEquals("half way", 0.5f, state().axes[0], 0.02f)
        move(0, b.cx + 20 + b.w * 0.15f, b.cy - 10 - b.w)
        assertEquals("to the stop and no further", -1f, state().axes[1], 0.01f)
        val (zero, one) = buttonBoxes(part(Kind.BUTTONS).box)
        down(1, zero.cx, zero.cy)
        assertTrue(held(Machine.BUTTON0) && !held(Machine.BUTTON1))
        move(1, (zero.cx + one.cx) / 2, zero.cy)
        assertTrue(held(Machine.BUTTON0) && held(Machine.BUTTON1))
        move(1, one.cx, one.cy)
        assertTrue(!held(Machine.BUTTON0) && held(Machine.BUTTON1))
        up(1); up(0)
        waitFor("the middle") { state().run { axes[0] == 0f && axes[1] == 0f && !held(Machine.BUTTON1) } }
    }

    @Test fun aPaddleStaysWhereItIsLeft() {
        assumeTrue(touch)
        inst.runOnMainSync { Native.setControllerMode(1); Session.changed() }
        waitFor("paddles") { view.scene.parts.count { it.kind == Kind.KNOB } == 2 }
        val b = part(Kind.KNOB, 1).box
        val r = b.w * 0.4f
        val from = state().axes[1]
        down(0, b.cx, b.cy - r)
        for (deg in 0..60 step 2) Math.toRadians(deg.toDouble()).let { move(0, b.cx + (Math.sin(it) * r).toFloat(), b.cy - (Math.cos(it) * r).toFloat()) }
        up(0)
        val now = state().axes[1]
        assertTrue("$from to $now", now - from in 0.35f..0.55f || now == 1f)
        assertEquals("the other", 0f, state().axes[0], 0.6f)
        SystemClock.sleep(300)
        assertEquals(now, state().axes[1], 0.001f)
        val button = part(Kind.BUTTON, 1).box
        down(0, button.cx, button.cy)
        assertTrue(held(Machine.paddle(1, Machine.PRESS)) && !held(Machine.paddle(0, Machine.PRESS)))
        up(0)
    }

    @Test fun theKeyboardOnTheScreen() {
        assumeTrue(touch)
        val before = picture()
        press("↓")
        waitFor("the bar one down") { picture() != before }
        press("↑")
        waitFor("the bar back") { picture() == before }
        press("shift")
        assertTrue("shift waits", lit("shift") and 2 != 0)
        press("shift")
        // an Apple key: held while held, and a tap waits
        cap("open").let { (x, y) -> down(3, x, y) }
        assertTrue(held(Machine.BUTTON0))
        SystemClock.sleep(400)
        up(3)
        assertTrue(!held(Machine.BUTTON0))
        press("open")
        assertTrue("a tap waits", held(Machine.BUTTON0))
        press("open")
        waitFor("let go") { !held(Machine.BUTTON0) }
    }

    @Test fun resetWantsControl() {
        assumeTrue(touch)
        val frames = Native.frameCount()
        press("reset")
        SystemClock.sleep(1000)
        assertTrue(picture() != 0 && Native.frameCount() > frames)
        press("control")
        press("open")
        press("reset")                                      // a reboot: CONFIG comes again
        SystemClock.sleep(700)
        config("after a reboot")
    }

    @Test fun thePictureAndItsPace() {
        for (name in listOf(Machine.ENHANCED, Machine.IIGS)) {
            if (name !in Roms.available(Session.romsFolder)) continue
            machine(name)
            val from = Native.frameCount()
            val t = SystemClock.elapsedRealtimeNanos()
            SystemClock.sleep(5000)
            val hz = (Native.frameCount() - from) * 1e9 / (SystemClock.elapsedRealtimeNanos() - t)
            assertTrue("$name: $hz frames a second", hz in 58.5..61.0)
        }
    }

    @Test fun everyMachineStarts() {
        for (name in Roms.available(Session.romsFolder)) {
            Native.setStr("machine", name)
            Session.restart()
            waitFor("restart") { Session.state.value != Session.State.RUNNING }
            waitFor("$name running") { Session.state.value == Session.State.RUNNING }
            waitFor("$name's FujiNet") { state().linked }
            waitFor("$name's picture") { picture(20) != 0 }      // for some, no more than a name
        }
        machine(Machine.ENHANCED)
    }

    /** Before the enhanced //e the ROM starts a Disk II alone, so FujiNet takes a PR#7. */
    @Test fun olderMachinesStartFujiNetByHand() {
        for (name in listOf("Apple ][+", "Apple //e").filter { it in Roms.available(Session.romsFolder) }) {
            Native.setStr("machine", name)
            Session.restart()
            waitFor("restart") { Session.state.value != Session.State.RUNNING }
            waitFor("$name's FujiNet") { Session.state.value == Session.State.RUNNING && state().linked }
            SystemClock.sleep(2000)
            Native.warmReset()
            SystemClock.sleep(1500)
            inst.sendStringSync("PR#7")
            tap(KeyEvent.KEYCODE_ENTER)
            config(name)
        }
        machine(Machine.ENHANCED)
    }

    @Test fun thereAndBackManyTimes() {
        assumeTrue(Machine.IIGS in Roms.available(Session.romsFolder))
        repeat(6) { machine(Machine.IIGS); machine(Machine.ENHANCED) }
    }

    @Test fun powerCycles() = repeat(3) {
        Session.powerCycle()
        SystemClock.sleep(1500)
        config("cycle $it")
    }

    /** FujiNet's web page restarts it by ending it. */
    @Test fun theWebPageRestarts() = repeat(3) {
        runCatching { (URL(Native.webUiUrl().trimEnd('/') + "/restart").openConnection() as HttpURLConnection).run { connectTimeout = 3000; readTimeout = 3000; responseCode } }
        SystemClock.sleep(3000)
        waitFor("FujiNet again") { Native.fujinetRunning() && state().linked }
        config("restart $it")
    }

    @Test fun theMonitorIsTheReferences() {
        val said = Native.checkMonitor()
        assertTrue(said, said.isNotEmpty() && "FAIL" !in said)
    }

    @Test fun leavingLetsGo() {
        assumeTrue(touch)
        val zero = buttonBoxes(part(Kind.BUTTONS).box).first
        down(0, zero.cx, zero.cy)
        assertTrue(held(Machine.BUTTON0))
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        waitFor("button 0 let go") { !held(Machine.BUTTON0) }
        assertTrue("the machine goes on", Native.isRunning())
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        fingers.clear()
    }
}
