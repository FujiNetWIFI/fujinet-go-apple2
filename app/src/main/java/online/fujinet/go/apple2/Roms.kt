package online.fujinet.go.apple2

import java.io.File
import java.util.zip.CRC32
import online.fujinet.go.apple2.core.Machine

/**
 * The ROM files that the machines and the cards read, under the names they look
 * for. The app has none of them: the user imports their own.
 */
enum class Rom(val file: String, val size: Int, val crc: Long, val title: String) {
    ENHANCED("Apple2e_Enhanced.rom", 16384, 0x1D70B193, "Enhanced //e system ROM"),
    E_VIDEO("Apple2e_Enhanced_Video.rom", 4096, 0x2651014D, "//e video ROM"),
    IIE("Apple2e.rom", 16384, 0x281592E5, "Original //e system ROM"),
    II("Apple2.rom", 12288, 0x2AF3A6C1, "Original ][ system ROM"),
    PLUS("Apple2_Plus.rom", 12288, 0x1D05C1B1, "][+ system ROM"),
    II_VIDEO("Apple2_Video.rom", 2048, 0x64F415C6, "][ and ][+ video ROM"),
    JPLUS("Apple2_JPlus.rom", 12288, 0x74387FEE, "][ J-Plus system ROM"),
    JPLUS_VIDEO("Apple2_JPlus_Video.rom", 2048, 0x487104B5, "][ J-Plus video ROM"),
    PRAVETS82("PRAVETS82.ROM", 12288, 0x85DA8337, "Pravets 82 system ROM"),
    CHARSET82("CHARSET82.bmp", 8254, 0x33F1D263, "Pravets 82 characters"),
    PRAVETS8M("PRAVETS8M.ROM", 12288, 0xCAF613EF, "Pravets 8M system ROM"),
    CHARSET8M("CHARSET8M.bmp", 8254, 0x9ABB0337, "Pravets 8M characters"),
    PRAVETS8A("PRAVETS8C.ROM", 16384, 0x59B1FA01, "Pravets 8A system ROM"),
    CHARSET8A("CHARSET8C.bmp", 16446, 0xA41A9C96, "Pravets 8A characters"),
    BASE64A("Base64A.rom", 49152, 0x40AD9664, "Base64A system ROM"),
    BASE64A_VIDEO("Base64A_German_Video.rom", 4096, 0xA3A51DE9, "Base64A video ROM"),
    TK3000("TK3000e.rom", 16384, 0x5B1E8AB2, "TK3000 //e system ROM"),
    IIGS_01("iigs-rom01.rom", 128 * 1024, 0x42F124B0, "Apple IIgs ROM 01"),
    IIGS_03("iigs-rom03.rom", 256 * 1024, 0, "Apple IIgs ROM 03"),
    DISK2("DISK2.rom", 256, 0xCE7144F6, "Disk ][ card"),
    DISK2_13("DISK2-13sector.rom", 256, 0xD34EB2FF, "Disk ][ card, 13 sectors"),
    MOUSE("MouseInterface.rom", 2048, 0x0BCD1E8E, "Mouse card"),
    SSC("SSC.rom", 2048, 0xB7539D4C, "Super Serial Card"),
    PARALLEL("Parallel.rom", 256, 0x2813909E, "Parallel printer card"),
    CLOCK("ThunderClockPlus.rom", 2048, 0x1B99C4E3, "ThunderClock Plus card"),
    TK_CLOCK("TKClock.rom", 2304, 0x769646CD, "TK3000 clock card"),
    FREEZES("Freezes_Non-autostart_F8_Rom.rom", 2048, 0xE47E2259, "Freeze's F8 ROM");
}

object Roms {
    /** What each model needs to start. */
    val SETS: Map<String, List<Rom>> = linkedMapOf(
        Machine.ENHANCED to listOf(Rom.ENHANCED, Rom.E_VIDEO),
        "Apple ][ (Original)" to listOf(Rom.II, Rom.II_VIDEO),
        "Apple ][+" to listOf(Rom.PLUS, Rom.II_VIDEO),
        "Apple ][ J-Plus" to listOf(Rom.JPLUS, Rom.JPLUS_VIDEO),
        "Apple //e" to listOf(Rom.IIE, Rom.E_VIDEO),
        "Pravets 82" to listOf(Rom.PRAVETS82, Rom.CHARSET82),
        "Pravets 8M" to listOf(Rom.PRAVETS8M, Rom.CHARSET8M),
        "Pravets 8A" to listOf(Rom.PRAVETS8A, Rom.CHARSET8A),
        "Base64A" to listOf(Rom.BASE64A, Rom.BASE64A_VIDEO),
        "TK3000 //e" to listOf(Rom.TK3000, Rom.E_VIDEO),
        Machine.IIGS to listOf(Rom.IIGS_01),
    )
    val CARDS = listOf(Rom.DISK2, Rom.MOUSE)

    fun has(folder: File, rom: Rom) = File(folder, rom.file).length() == rom.size.toLong()

    /** What [machine] still lacks. Either ROM will do for the IIgs. */
    fun missing(folder: File, machine: String): List<Rom> =
        if (machine == Machine.IIGS && has(folder, Rom.IIGS_03)) emptyList()
        else SETS[machine].orEmpty().filterNot { has(folder, it) }

    fun available(folder: File): List<String> = SETS.keys.filter { missing(folder, it).isEmpty() }

    /** [exact] when these are the bytes that everybody's copy has. */
    class Found(val rom: Rom, val image: ByteArray, val exact: Boolean)

    /** A whole ROM: by its bytes, or by its name and size, or by what is in it. */
    fun identify(name: String, image: ByteArray): Found? {
        val crc = crc(image)
        Rom.entries.firstOrNull { it.crc == crc && it.crc != 0L }?.let { return Found(it, image, true) }
        if (image.size == Rom.IIGS_01.size || image.size == Rom.IIGS_03.size) {
            // its reset vector points into the ROM
            val vector = image[image.size - 3].toInt() and 0xFF
            return if (vector < 0xC0) null else Found(if (image.size == Rom.IIGS_03.size) Rom.IIGS_03 else Rom.IIGS_01, image, image.size == Rom.IIGS_03.size)
        }
        val base = name.substringAfterLast('/')
        Rom.entries.firstOrNull { it.file.equals(base, ignoreCase = true) && it.size == image.size }?.let { return Found(it, image, false) }
        return looksLike(image)?.let { Found(it, image, false) }
    }

    /** Another revision of a system ROM says what it is at $FBB3 and $FBC0. */
    private fun looksLike(image: ByteArray): Rom? {
        fun at(address: Int) = image[image.size - 0x10000 + address].toInt() and 0xFF
        return when (image.size) {
            Rom.ENHANCED.size -> if (at(0xFBB3) != 0x06 || at(0xFFFD) < 0xC0) null else if (at(0xFBC0) == 0xE0) Rom.ENHANCED else if (at(0xFBC0) == 0xEA) Rom.IIE else null
            Rom.PLUS.size -> if (at(0xFFFD) < 0xC0) null else when (at(0xFBB3)) { 0xEA -> Rom.PLUS; 0x38 -> Rom.II; else -> null }
            Rom.DISK2.size -> if (image[1].toInt() == 0x20 && image[3].toInt() == 0 && image[5].toInt() == 3 && image[7].toInt() == 0x3C) Rom.DISK2 else null
            else -> null
        }
    }

    /** The chips of a machine that has its ROM in several, as MAME's zips do. */
    private val CHIPS: Map<Rom, List<Long>> = mapOf(
        Rom.ENHANCED to listOf(0x443AA7C4, 0x95E10034),
        Rom.IIE to listOf(0xE248835E, 0xFC3D59D8),
        Rom.TK3000 to listOf(0x961ECFF6, 0x8B05EFDF),
        Rom.II to listOf(0x4234E88A, 0x3F55D17F, 0xC0A4AD3B, 0xA99C2CF6, 0x62230D38, 0x020A86D0),
        Rom.PLUS to listOf(0x6F05F949, 0x1F08087C, 0x2B8D9A89, 0x5719871A, 0x9A04EECF, 0x079589C4),
        Rom.JPLUS to listOf(0x6F05F949, 0x1F08087C, 0x2B8D9A89, 0x5719871A, 0x9A04EECF, 0x6EA8379B),
    )

    /** Every ROM in [files], names and bytes, whole ones and those that are there in chips. */
    fun find(files: List<Pair<String, ByteArray>>): List<Found> {
        val whole = files.mapNotNull { (name, image) -> identify(name, image) }
        val byCrc = files.associate { crc(it.second) to it.second }
        val joined = CHIPS.filterValues { chips -> chips.all { it in byCrc } }
            .map { (rom, chips) -> Found(rom, chips.map { byCrc.getValue(it) }.reduce(ByteArray::plus), true) }
        return (joined + whole).sortedByDescending { it.exact }.distinctBy { it.rom }
    }

    fun crc(image: ByteArray): Long = CRC32().apply { update(image) }.value
}
