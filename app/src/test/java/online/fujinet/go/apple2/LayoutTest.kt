package online.fujinet.go.apple2

import java.io.File
import kotlin.math.abs
import online.fujinet.go.apple2.ui.Box
import online.fujinet.go.apple2.ui.Cap
import online.fujinet.go.apple2.ui.KeyCaps
import online.fujinet.go.apple2.ui.Kind
import online.fujinet.go.apple2.ui.Layout
import online.fujinet.go.apple2.ui.LayoutOptions
import online.fujinet.go.apple2.ui.Scene
import online.fujinet.go.apple2.ui.analog
import online.fujinet.go.apple2.ui.buttonBits
import online.fujinet.go.apple2.ui.knobTurn
import online.fujinet.go.apple2.ui.sector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    private data class Device(val name: String, val w: Float, val h: Float, val dp: Float)
    private val devices = listOf(
        Device("phone", 1080f, 2140f, 2.625f), Device("phone on its side", 2300f, 1080f, 2.625f),
        Device("small phone", 720f, 1180f, 2f), Device("small phone on its side", 1280f, 670f, 2f),
        Device("cover screen", 1056f, 900f, 2.6f), Device("tablet", 1600f, 2400f, 2f),
        Device("tablet on its side", 2560f, 1500f, 2f), Device("split screen", 1080f, 1000f, 2.625f),
    )
    private val iie = KeyCaps.parse(File("src/test/resources/keys-iie.txt").readText())
    private val iigs = KeyCaps.parse(File("src/test/resources/keys-iigs.txt").readText())

    private fun all(test: (String, Device, LayoutOptions, Scene) -> Unit) {
        val bits = listOf(false, true)
        for (d in devices) for (keys in listOf(iie, iigs)) for (what in 1..3) for (paddles in 0..2) for (swap in bits) for (ratio in listOf(4f / 3f, 1.6f)) {
            val o = LayoutOptions(controls = what and 1 != 0, keyboard = what and 2 != 0, paddles = paddles > 0, bothPaddles = paddles == 2,
                ratio = ratio, keysW = keys.width, keysH = keys.height, swapSides = swap)
            test("${d.name} $o", d, o, Layout.compute(d.w, d.h, d.dp, o))
        }
    }
    private fun Box.inside(o: Box) = x >= o.x - 1 && y >= o.y - 1 && right <= o.right + 1 && bottom <= o.bottom + 1
    private fun Box.meets(o: Box) = x < o.right - 1 && o.x < right - 1 && y < o.bottom - 1 && o.y < bottom - 1
    private fun shown(d: Device, o: LayoutOptions) = o.controls && (!o.keyboard || Layout.bothFit(d.w, d.h, d.dp, o))

    @Test fun everythingIsOnTheScreenAndApart() = all { name, d, _, s ->
        val screen = Box(0f, 0f, d.w, d.h)
        assertTrue(name, s.picture.inside(screen) && s.picture.w > 0)
        val menu = Box(d.w - 44 * d.dp, 0f, 44 * d.dp, 44 * d.dp)
        val apart = s.cases + listOfNotNull(s.keyboard)
        for (b in apart) assertTrue("$name $b", b.inside(screen) && !b.meets(s.picture))
        for (c in s.cases) assertTrue("$name keyboard on a case", s.keyboard?.meets(c) != true)
        for (p in s.parts) {
            assertTrue("$name $p", p.box.inside(screen) && p.box.w > 0 && p.box.h > 0 && p.box.inside(p.reach))
            assertTrue("$name $p", !p.reach.meets(s.picture) && s.keyboard?.meets(p.reach) != true)
            if (!Layout.upright(d.w, d.h, d.dp)) assertTrue("$name $p under the menu button", !p.reach.meets(menu))
        }
        for ((i, a) in s.parts.withIndex()) for (b in s.parts.drop(i + 1)) assertTrue("$name $a $b", !a.reach.meets(b.reach))
    }

    @Test fun everyControlIsThereAndAnswers() = all { name, d, o, s ->
        val want = when {
            !shown(d, o) -> emptyList()
            !o.paddles -> listOf(Kind.STICK, Kind.BUTTONS, Kind.PLUG, Kind.MODE)
            else -> listOf(Kind.KNOB, Kind.BUTTON).flatMap { k -> List(if (o.bothPaddles) 2 else 1) { k } } + listOf(Kind.PLUG, Kind.MODE)
        }
        assertEquals(name, want.sorted(), s.parts.map { it.kind }.sorted())
        assertEquals(name, o.keyboard, s.keyboard != null)
        s.parts.forEachIndexed { i, p -> assertEquals("$name $p", i, s.hit(p.box.cx, p.box.cy)) }
        if (shown(d, o)) {
            val left = s.parts.first { it.kind == Kind.STICK || (it.kind == Kind.KNOB && it.paddle == 0) }
            assertEquals("$name sides", o.swapSides, left.box.cx > d.w / 2)
        }
    }

    @Test fun fingersFit() = all { name, d, o, s ->
        // a phone on its side with a keyboard too is the least of them
        val tight = o.keyboard && d.h < 420 * d.dp
        for (p in s.parts) when (p.kind) {
            Kind.STICK, Kind.KNOB -> assertTrue("$name $p ${p.box.w / d.dp}", p.box.w >= (if (tight) 60 else 72) * d.dp)
            Kind.BUTTONS -> assertTrue("$name $p ${p.box.h / d.dp}", p.box.h >= 38 * d.dp)
            Kind.BUTTON -> assertTrue("$name $p ${p.box.h / d.dp}", p.box.h >= 36 * d.dp)
            else -> assertTrue("$name $p ${p.reach.w / d.dp} ${p.reach.h / d.dp}", p.reach.w >= 60 * d.dp && p.reach.h >= (if (tight) 24 else 32) * d.dp)
        }
        s.keyboard?.let { b ->
            val keys = (if (o.keysW < 18) iie else iigs).let { if (s.compact) it.compact() else it }
            val w = b.w / keys.width * KeyCaps.PITCH / d.dp
            val h = b.h / keys.height * KeyCaps.PITCH / d.dp
            assertTrue("$name keys $w x $h", w >= 30 && h >= if (d.h < 420 * d.dp) 30 else 34)
        }
    }

    @Test fun thePictureIsNotTiny() = all { name, d, _, s ->
        assertTrue("$name ${s.picture.w / d.dp} ${s.picture.h / d.dp}", s.picture.h >= 108 * d.dp && s.picture.w >= 140 * d.dp)
    }

    @Test fun withoutControlsThePictureHasItAll() {
        val s = Layout.compute(1920f, 1080f, 2f, LayoutOptions(controls = false, keyboard = false))
        assertEquals(Box(0f, 0f, 1920f, 1080f), s.picture)
        assertTrue(s.parts.isEmpty())
    }

    @Test fun theRemotesKeyboard() {
        for (k in listOf(iie, iigs)) {
            val s = Layout.remote(1920f, 1080f, LayoutOptions(keysW = k.width, keysH = k.height))
            assertTrue(s.keyboard!!.inside(Box(0f, 0f, 1920f, 1080f)) && !s.keyboard!!.meets(s.picture) && s.picture.h > 600)
        }
    }

    // ---- the keyboard ----

    @Test fun everyCapIsHitAndNothingBetweenTwo() {
        for (keys in listOf(iie, iie.compact(), iigs, iigs.compact())) {
            for (cap in keys.caps) if (!cap.blank) assertEquals(cap.legend, cap.index, keys.hit(cap.box.cx + cap.notchW / 2, cap.box.cy + cap.notchH / 4))
            for ((i, a) in keys.caps.withIndex()) for (b in keys.caps.drop(i + 1))
                assertTrue("${a.legend} on ${b.legend}", !a.box.inset(0.02f).run { x < b.box.right && b.box.x < right && y < b.box.bottom && b.box.y < bottom } || a.notchW > 0 || b.notchW > 0)
        }
    }

    @Test fun theSmallKeyboardHasEveryKey() {
        for (keys in listOf(iie, iigs)) {
            val small = keys.compact()
            assertEquals(10 * KeyCaps.PITCH - KeyCaps.GAP, small.width, 0.001f)
            for (c in small.caps) assertTrue(c.legend, c.box.right <= small.width + 0.01f && c.box.bottom <= small.height + 0.01f)
            // all but the second shift and the IIgs's keypad
            val missing = keys.caps.filter { !it.blank }.map { it.name }.toSet() - small.caps.map { it.name }.toSet()
            assertTrue("$missing", missing.all { it in setOf("clear", "enter", "/", "*", "+") })
            assertTrue(small.caps.any { it.kind == Cap.SPACE })
        }
    }

    @Test fun aRemoteReachesEveryKey() {
        for (keys in listOf(iie, iigs)) {
            val seen = hashSetOf(keys.caps.first { it.name == "return" }.index)
            val todo = ArrayDeque(seen)
            while (todo.isNotEmpty()) todo.removeFirst().let { at ->
                for ((dx, dy) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) keys.beside(at, dx, dy).let { if (seen.add(it)) todo += it }
            }
            assertEquals(keys.caps.filter { !it.blank && it.index !in seen }.map { it.legend }, emptyList<String>())
        }
    }

    // ---- the stick, the buttons and the knobs ----

    @Test fun theStickGoesToItsStopsAndNoFurther() {
        assertEquals(0f to 0f, analog(0f, 0f, 50f))
        assertEquals(0.5f to -1f, analog(25f, -80f, 50f))
    }

    @Test fun eightWaysWithoutLettingGo() {
        var held = -1
        val seen = ArrayList<Int>()
        for (deg in 0..360) {
            val a = Math.toRadians(deg.toDouble())
            held = sector((Math.sin(a) * 70).toFloat(), (-Math.cos(a) * 70).toFloat(), 100f, held)
            if (seen.lastOrNull() != held) seen += held
        }
        assertEquals((0..7).toList() + 0, seen)
        assertEquals(-1, sector(5f, 5f, 100f))
    }

    @Test fun oneThumbHoldsBothButtons() {
        val b = Box(100f, 0f, 225f, 100f)
        assertEquals(1, buttonBits(150f, b))
        assertEquals(2, buttonBits(275f, b))
        assertEquals(3, buttonBits(212f, b))
        val seen = ArrayList<Int>()
        var held = 0
        for (x in 100..325) { held = buttonBits(x.toFloat(), b, held); if (seen.lastOrNull() != held) seen += held }
        assertEquals(listOf(1, 3, 2), seen)
    }

    @Test fun goingRoundTheKnobTurnsIt() {
        var turned = 0f
        var x = 0f
        var y = -80f
        for (deg in 1..90) {
            val a = Math.toRadians(deg.toDouble())
            val nx = (Math.sin(a) * 80).toFloat()
            val ny = (-Math.cos(a) * 80).toFloat()
            turned += knobTurn(x, y, nx - x, ny - y, 100f)
            x = nx; y = ny
        }
        assertTrue("$turned", abs(turned - 90 / 135f) < 0.02f)
        assertTrue("near the middle a small step is a small turn", abs(knobTurn(1f, 0f, 0f, 4f, 100f)) < 0.01f)
    }
}
