package online.fujinet.go.apple2

import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.locks.LockSupport
import online.fujinet.go.apple2.core.Machine
import online.fujinet.go.apple2.core.Native
import online.fujinet.go.apple2.ui.ControlsView
import online.fujinet.go.apple2.ui.Kind
import online.fujinet.go.apple2.ui.buttonBoxes
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How long a press takes to be held in the machine: the app's own part, from
 * the event reaching its window, and the whole way from Android's injector.
 */
@RunWith(AndroidJUnit4::class)
class LatencyTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val c = IntArray(7)
    private val axes = FloatArray(2)
    private fun held(): Boolean { Native.controls(c, axes); return c[0] shr Machine.BUTTON0 and 1 != 0 }

    private fun key(action: Int): KeyEvent {
        val now = SystemClock.uptimeMillis()              // an older one is dropped as stale
        return KeyEvent(now, now, action, KeyEvent.KEYCODE_NUMPAD_0, 0)
    }

    private fun report(name: String, ms: List<Double>): Double {
        val s = ms.sorted()
        inst.sendStatus(0, Bundle().apply {
            putString("stream", "\n$name ms: median %.2f, 95%% %.2f, worst %.2f\n".format(s[s.size / 2], s[s.size * 95 / 100], s.last()))
        })
        return s[s.size / 2]
    }

    private fun find(v: View): ControlsView? = when (v) {
        is ControlsView -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
        else -> null
    }

    @Test fun aPressArrivesAtOnce() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            while (Session.state.value != Session.State.RUNNING) SystemClock.sleep(50)
            inst.runOnMainSync { Native.setControllerMode(0); Session.changed() }
            SystemClock.sleep(2000)
            lateinit var window: View
            scenario.onActivity { window = it.window.decorView }

            val app = (1..200).map {
                SystemClock.sleep(17)
                var took = 0.0
                inst.runOnMainSync {
                    val t = System.nanoTime()
                    window.dispatchKeyEventPreIme(key(KeyEvent.ACTION_DOWN))
                    took = (System.nanoTime() - t) / 1e6
                    check(held())
                    window.dispatchKeyEventPreIme(key(KeyEvent.ACTION_UP))
                }
                took
            }
            assertTrue("a key, in the app", report("key, in the app", app) < 2)

            find(window)?.takeIf { v -> v.scene.parts.any { it.kind == Kind.BUTTONS } }?.let { v ->
                val part = v.scene.parts.first { it.kind == Kind.BUTTONS }
                val one = buttonBoxes(part.box).first
                val at = IntArray(2).also(v::getLocationInWindow)
                val touch = (1..200).map {
                    SystemClock.sleep(17)
                    var took = 0.0
                    inst.runOnMainSync {
                        val now = SystemClock.uptimeMillis()
                        fun event(action: Int) = MotionEvent.obtain(now, now, action, one.cx + at[0], one.cy + at[1], 0)
                            .apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
                        val t = System.nanoTime()
                        window.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN))
                        took = (System.nanoTime() - t) / 1e6
                        check(held())
                        window.dispatchTouchEvent(event(MotionEvent.ACTION_UP))
                    }
                    took
                }
                assertTrue("a touch, in the app", report("touch, in the app", touch) < 4)
            }

            report("key, all the way", (1..100).map {
                SystemClock.sleep(17L + it % 13)
                val t = System.nanoTime()
                inst.uiAutomation.injectInputEvent(key(KeyEvent.ACTION_DOWN), false)
                while (!held() && System.nanoTime() - t < 1_000_000_000) LockSupport.parkNanos(200_000)
                val took = (System.nanoTime() - t) / 1e6
                inst.uiAutomation.injectInputEvent(key(KeyEvent.ACTION_UP), false)
                while (held() && System.nanoTime() - t < 2_000_000_000) LockSupport.parkNanos(200_000)
                took
            })
        }
    }
}
