package online.fujinet.go.apple2

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** From version 1. */
class UpgradeTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun theConfigKeepsItsHosts() {
        assertNull(RuntimeInstaller.repaired("[General]\nx=1\n\n[BOIP]\nenabled=1\n"))
        assertEquals("", RuntimeInstaller.repaired(""))
        assertEquals("", RuntimeInstaller.repaired("\u0000\u0000"))
        val fixed = RuntimeInstaller.repaired("[Host1]\ntype=TNFS\nname=my.host\n")!!
        assertTrue(fixed.startsWith("[Host1]\ntype=TNFS\nname=my.host\n"))
        assertTrue("[BOIP]\nenabled=1\n" in fixed && "port=1985" in fixed)
        assertNull(RuntimeInstaller.repaired(fixed))
    }

    @Test fun theRomsMove() {
        val old = tmp.newFolder("applewin", "roms")
        val new = File(tmp.root, "roms")
        File(old, "Apple2e_Enhanced.rom").writeText("old")
        File(old, "DISK2.rom").writeText("old")
        RuntimeInstaller.moveRoms(old, new)
        assertEquals("old", File(new, "DISK2.rom").readText())
        File(new, "DISK2.rom").writeText("new")
        File(old, "DISK2.rom").writeText("old")
        RuntimeInstaller.moveRoms(old, new)
        assertEquals("one that is there stays", "new", File(new, "DISK2.rom").readText())
        RuntimeInstaller.moveRoms(File(tmp.root, "none"), new)
    }

    @Test fun theSettingsCarryOver() {
        val got = RuntimeInstaller.migrated(mapOf("machine" to "Apple ][+", "slot4" to "Mouse", "joystickDigital" to true,
            "keyboardHaptics" to false, "unknown" to 3, "slot5" to null))
        assertEquals(mapOf("machine" to "Apple ][+", "slot4" to "Mouse", "touch_digital" to 1, "keyboard_haptics" to 0), got)
        assertTrue(RuntimeInstaller.migrated(emptyMap<String, Any>()).isEmpty())
    }
}
