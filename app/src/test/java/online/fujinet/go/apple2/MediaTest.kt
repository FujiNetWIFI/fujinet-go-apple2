package online.fujinet.go.apple2

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun raw(fill: Int, size: Int = 143360) = ByteArray(size) { fill.toByte() }
    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> for ((n, b) in files) { z.putNextEntry(ZipEntry(n)); z.write(b) } }
    }.toByteArray()

    @Test fun disksAndRomsAreSortedOut() {
        val mouse = ByteArray(2048)
        val haul = Media.sort(listOf("GAME.DSK" to raw(1), "all.zip" to zip("a/two.po" to raw(2), "readme.txt" to raw(3), "MouseInterface.rom" to mouse)))
        assertEquals(listOf("GAME.DSK", "a/two.po"), haul.disks.map { it.first })
        assertEquals(listOf(Rom.MOUSE), haul.roms.map { it.rom })
    }

    @Test fun whatIsNothing() {
        val haul = Media.sort(listOf("notes.txt" to raw(1, 300), "tiny.dsk" to raw(1, 12), "bad.zip" to byteArrayOf(80, 75, 3, 4, 0, 0)))
        assertTrue(haul.disks.isEmpty() && haul.roms.isEmpty())
    }

    @Test fun nothingIsWrittenOver() {
        val first = Media.unique(tmp.root, "work.po", raw(1))
        assertEquals("work.po", first.name)
        assertEquals("the same disk again", "work.po", Media.unique(tmp.root, "work.po", raw(1)).name)
        val second = Media.unique(tmp.root, "work.po", raw(2))
        assertEquals("work 2.po", second.name)
        assertArrayEquals(raw(1), first.readBytes())
        assertEquals("work 3.po", Media.unique(tmp.root, "work.po", raw(3)).name)
    }

    @Test fun namesAreSafe() {
        assertEquals("passwd", Media.safeName("../../etc/passwd"))
        assertEquals("a_b.po", Media.safeName("a:b.po"))
        assertEquals("file", Media.safeName(".."))
    }
}
