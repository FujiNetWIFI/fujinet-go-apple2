package online.fujinet.go.apple2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MouseTest {
    private val sent = ArrayList<Triple<Int, Int, Boolean>>()
    private val later = ArrayList<() -> Unit>()
    private val pad = Trackpad(MouseMover { x, y, b -> sent += Triple(x, y, b) }) { _, then -> later += then }
    private fun moved() = sent.sumOf { it.first } to sent.sumOf { it.second }
    private fun held() = sent.lastOrNull()?.third ?: false
    private fun settle() { later.forEach { it() }; later.clear() }

    @Test fun smallMovementsAddUp() {
        pad.scaleX = 0.3f
        pad.down(0, 0f, 0f, 0)
        for (i in 1..100) pad.move(0, i.toFloat(), 0f)
        assertTrue("${moved()}", moved().first in 29..30)
        assertTrue(!held())
        pad.up(0, 1000)
        assertTrue("no click after a movement", sent.none { it.third })
    }

    @Test fun aTapClicks() {
        pad.down(0, 5f, 5f, 0); pad.up(0, 80)
        assertTrue(held())
        settle()
        assertTrue(!held())
        assertEquals(2, sent.size)
    }

    @Test fun tapTwiceIsADoubleClick() {
        pad.down(0, 5f, 5f, 0); pad.up(0, 60)
        pad.down(0, 5f, 5f, 120); pad.up(0, 180)
        settle()
        val presses = sent.zipWithNext().count { (a, b) -> !a.third && b.third } + if (sent[0].third) 1 else 0
        assertEquals("$sent", 2, presses)
        assertTrue(!held())
    }

    @Test fun tapAndHoldDrags() {
        pad.down(0, 5f, 5f, 0); pad.up(0, 60)
        pad.down(0, 5f, 5f, 150)
        settle()
        assertTrue("the first tap's end does not let go of it", held())
        pad.move(0, 105f, 5f)
        assertTrue(held())
        pad.up(0, 900)
        assertTrue(!held())
        assertEquals(100, moved().first)
    }

    @Test fun aSecondFingerHolds() {
        pad.down(0, 0f, 0f, 0); pad.down(1, 50f, 50f, 100)
        assertTrue(held())
        pad.move(0, 40f, 0f)
        pad.up(1, 700)
        assertTrue(!held())
        pad.up(0, 720)
        settle()
        assertTrue(!held())
    }

    @Test fun lettingGo() {
        pad.down(0, 0f, 0f, 0); pad.down(1, 50f, 50f, 100); pad.letGo()
        assertTrue(!held())
    }
}
