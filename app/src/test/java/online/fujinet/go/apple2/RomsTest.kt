package online.fujinet.go.apple2

import java.io.File
import online.fujinet.go.apple2.core.Machine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Made-up images only: no ROM is in the repository. */
class RomsTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun put(rom: Rom) = File(tmp.root, rom.file).writeBytes(ByteArray(rom.size))

    private fun system(size: Int, fbb3: Int, fbc0: Int) = ByteArray(size).also {
        it[size - 0x10000 + 0xFBB3] = fbb3.toByte()
        it[size - 0x10000 + 0xFBC0] = fbc0.toByte()
        it[size - 3] = 0xFA.toByte()
    }

    @Test fun anotherRevisionIsKnownByWhatIsInIt() {
        assertEquals(Rom.ENHANCED, Roms.identify("x.bin", system(16384, 0x06, 0xE0))!!.rom)
        assertEquals(Rom.IIE, Roms.identify("x.bin", system(16384, 0x06, 0xEA))!!.rom)
        assertEquals(Rom.PLUS, Roms.identify("x.bin", system(12288, 0xEA, 0))!!.rom)
        assertTrue(!Roms.identify("x.bin", system(12288, 0xEA, 0))!!.exact)
        assertEquals(Rom.IIGS_03, Roms.identify("gs", system(256 * 1024, 0, 0))!!.rom)
        assertEquals(Rom.IIGS_01, Roms.identify("gs", system(128 * 1024, 0, 0))!!.rom)
    }

    @Test fun byNameAndSizeTogether() {
        assertEquals(Rom.MOUSE, Roms.identify("a/mouseinterface.ROM", ByteArray(2048))!!.rom)
        assertNull(Roms.identify("MouseInterface.rom", ByteArray(2047)))
        assertNull(Roms.identify("readme.txt", ByteArray(2048)))
        assertNull(Roms.identify("empty 128K", ByteArray(128 * 1024)))
        assertNull(Roms.identify("a disk", ByteArray(143360)))
        assertNull(Roms.identify("nothing", ByteArray(0)))
    }

    @Test fun aMachineOpensWhenItsSetIsWhole() {
        assertTrue(Roms.available(tmp.root).isEmpty())
        put(Rom.ENHANCED)
        assertEquals(listOf(Rom.E_VIDEO), Roms.missing(tmp.root, Machine.ENHANCED))
        put(Rom.E_VIDEO)
        assertEquals(listOf(Machine.ENHANCED), Roms.available(tmp.root))
        put(Rom.IIGS_03)
        assertEquals("ROM 03 alone will do", listOf(Machine.ENHANCED, Machine.IIGS), Roms.available(tmp.root))
        File(tmp.root, Rom.ENHANCED.file).writeBytes(ByteArray(9))
        assertEquals("a cut file is none", listOf(Machine.IIGS), Roms.available(tmp.root))
    }

    @Test fun everyRomIsItsOwn() {
        assertEquals(Rom.entries.size, Rom.entries.map { it.file.lowercase() }.toSet().size)
        assertEquals(Rom.entries.size, Rom.entries.map { it.crc }.toSet().size)
    }
}
