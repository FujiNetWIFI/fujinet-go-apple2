package online.fujinet.go.apple2

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.WorkerThread
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import online.fujinet.go.apple2.core.Machine
import online.fujinet.go.apple2.core.Native
import online.fujinet.go.apple2.core.Options

/** Files the user picks: copied in, used from there, and copied out again. */
object Media {
    /** The largest disk image is 32 MB, and some have a header. */
    private const val MAX = 40 * 1024 * 1024
    private const val MAX_FILES = 200
    val DISKS = listOf("dsk", "do", "po", "2mg", "nib", "woz", "hdv")

    fun sdFolder(context: Context) = File(context.filesDir, "fujinet/SD").apply { mkdirs() }
    /** The images that go into the IIgs's own drives. */
    fun diskFolder(context: Context) = File(context.filesDir, "disks").apply { mkdirs() }
    /** Where files may be put from outside, for a device without a file picker. */
    fun dropFolder(context: Context): File? = context.getExternalFilesDir(null)

    fun images(folder: File): List<File> =
        folder.listFiles()?.filter { it.isFile && isDisk(it.name) }?.sortedBy { it.name.lowercase() }.orEmpty()

    fun isDisk(name: String) = name.substringAfterLast('.', "").lowercase() in DISKS

    // ---- what a picked file is ----

    /** ROMs and disks in [files], which may be zips. */
    class Haul(val roms: List<Roms.Found>, val disks: List<Pair<String, ByteArray>>)

    fun sort(files: List<Pair<String, ByteArray>>): Haul {
        val all = files.flatMap { (name, image) -> if (isZip(image)) unzip(image) else listOf(name to image) }
        return Haul(Roms.find(all), all.filter { isDisk(it.first) && it.second.size >= 1024 })
    }

    private fun isZip(image: ByteArray) = image.size > 4 && image[0] == 'P'.code.toByte() && image[1] == 'K'.code.toByte() && image[2].toInt() == 3

    private fun unzip(zip: ByteArray): List<Pair<String, ByteArray>> = buildList {
        ZipInputStream(zip.inputStream()).use { entries ->
            var total = 0L
            while (size < MAX_FILES) {
                val entry = entries.nextEntry ?: break
                if (entry.isDirectory) continue
                val image = entries.readAtMost(MAX) ?: continue
                total += image.size
                check(total <= 4L * MAX) { "The zip is too large" }
                add(entry.name to image)
            }
        }
    }

    private fun InputStream.readAtMost(max: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) return null
            out.write(buffer, 0, n)
        }
    }

    private fun read(context: Context, uri: Uri): Pair<String, ByteArray> {
        val input = context.contentResolver.openInputStream(uri) ?: error("The file could not be read")
        return name(context, uri) to (input.use { it.readAtMost(MAX) } ?: error("The file is too large"))
    }

    // ---- taking it in ----

    enum class For { ANY, ROMS, SD }

    @WorkerThread
    fun open(context: Context, uris: List<Uri>, want: For = For.ANY) = take(context, uris.map { read(context, it) }, want)

    @WorkerThread
    fun take(context: Context, files: List<Pair<String, ByteArray>>, want: For = For.ANY, saved: () -> Unit = {}) {
        val haul = sort(files)
        // a disk image is a disk, whatever else a lone file of its size could be
        val roms = if (want == For.SD) emptyList() else haul.roms.filterNot { rom -> haul.disks.any { it.second === rom.image } }
        val disks = if (want == For.ROMS) emptyList() else haul.disks
        val starting = roms.isNotEmpty() && importRoms(roms)
        for ((name, image) in disks) unique(sdFolder(context), safeName(name), image)
        if (disks.isNotEmpty()) {
            Session.say(if (disks.size == 1) "${safeName(disks[0].first)} is on the SD host: boot it from CONFIG" else "${disks.size} disks are on the SD host, for CONFIG to boot")
        }
        if (roms.isEmpty() && disks.isEmpty()) error(when (want) {
            For.ROMS -> "No Apple II ROM that this app knows is in ${files.firstOrNull()?.first ?: "it"}"
            For.SD -> "Not a disk image: ${DISKS.joinToString(" ") { ".$it" }}"
            For.ANY -> "Neither a disk image nor an Apple II ROM"
        })
        saved()
        if (starting) Session.restartNow() else Session.changed()
    }

    /** True when the machine has to start again for them. */
    private fun importRoms(roms: List<Roms.Found>): Boolean {
        val folder = Session.romsFolder.apply { mkdirs() }
        val before = Roms.available(folder)
        for (rom in roms) {
            val part = File(folder, ".part")
            part.writeBytes(rom.image)
            check(part.renameTo(File(folder, rom.rom.file))) { "${rom.rom.title} could not be saved" }
        }
        val new = Roms.available(folder) - before.toSet()
        val doubt = roms.filterNot { it.exact }
        Session.say(when {
            doubt.isNotEmpty() -> "${doubt[0].rom.title} imported. It is not the usual one: if the machine misbehaves, try another"
            new.isNotEmpty() -> "Ready: " + new.joinToString()
            roms.size == 1 -> "${roms[0].rom.title} imported"
            else -> "${roms.size} ROMs imported"
        })
        // only what the running machine reads is worth starting it again for
        val mine = Roms.SETS[Session.machine].orEmpty() + Roms.CARDS + Rom.IIGS_03
        return !Native.isRunning() || roms.any { it.rom in mine }
    }

    /** Takes in what is in the drop folder. */
    @WorkerThread
    fun importLeft(context: Context, want: For): Boolean {
        val files = dropFolder(context)?.listFiles()?.filter { it.isFile && it.length() in 1..MAX }.orEmpty()
        var any = false
        val read = files.map { it to (it.name to it.readBytes()) }
        val haul = read.filter { (_, f) -> sort(listOf(f)).let { h -> (want != For.SD && h.roms.isNotEmpty()) || (want != For.ROMS && h.disks.isNotEmpty()) } }
        if (haul.isNotEmpty()) {
            // together: a ROM can be there in chips
            take(context, haul.map { it.second }, want) { haul.forEach { it.first.delete() } }     // the app has its own copy now
            any = true
        }
        return any
    }

    // ---- the IIgs's drives ----

    /** Copies the image in and puts it into [drive]. */
    @WorkerThread
    fun insert(context: Context, uri: Uri, drive: Int) {
        val file = read(context, uri)
        val (name, image) = sort(listOf(file)).disks.firstOrNull() ?: error("${file.first} is not a disk image")
        insert(unique(diskFolder(context), safeName(name), image), drive)
    }

    @WorkerThread
    fun insert(image: File, drive: Int) {
        for (other in 0 until Machine.DRIVES) if (other != drive && Native.iigsDisk(other) == image.path) Native.iigsSetDisk(other, "")
        Native.iigsSetDisk(drive, image.path)?.let { error(it) }
        Session.say("${image.name} is in ${Options.DRIVES.names[drive]}" + if (drive >= 4) ". The IIgs sees it after a Power Cycle" else "")
        Session.changed()
    }

    fun eject(drive: Int) = Session.run {
        Native.iigsSetDisk(drive, "")?.let { error(it) }
        Session.changed()
    }

    /** The drive that has [image], or -1. */
    fun driveOf(image: File) = (0 until Machine.DRIVES).firstOrNull { Native.iigsDisk(it) == image.path } ?: -1

    fun remove(image: File) { if (driveOf(image) < 0) image.delete(); Session.changed() }

    @WorkerThread
    fun export(context: Context, image: File, to: Uri) {
        val out = context.contentResolver.openOutputStream(to, "wt") ?: error("${image.name} could not be saved there")
        out.use { image.inputStream().use { from -> from.copyTo(it) } }
        Session.say("${image.name} was saved")
    }

    /** For a device without a file picker. */
    @WorkerThread
    fun exportToDropFolder(context: Context, image: File) {
        val folder = File(dropFolder(context) ?: error("There is no shared folder"), "exported").apply { mkdirs() }
        image.copyTo(File(folder, image.name), overwrite = true)
        Session.say("${image.name} was saved to ${folder.path}")
    }

    // ---- names ----

    /** Writes it under [name], or "name 2" when that is another disk: the one
     *  there may have been written to. */
    fun unique(folder: File, name: String, image: ByteArray): File {
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.')
        var file = File(folder, name)
        var n = 2
        while (file.exists() && !(file.length() == image.size.toLong() && file.readBytes().contentEquals(image)))
            file = File(folder, "$base ${n++}.$ext")
        if (!file.exists()) file.writeBytes(image)
        return file
    }

    // The provider names the file: keep only what a name may hold.
    private fun name(context: Context, uri: Uri): String {
        val given = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment ?: "file"
        return safeName(given)
    }

    fun safeName(given: String): String =
        given.substringAfterLast('/').replace(Regex("""[\\:*?"<>|\u0000-\u001f]"""), "_").trimStart('.').ifBlank { "file" }.takeLast(120)
}
