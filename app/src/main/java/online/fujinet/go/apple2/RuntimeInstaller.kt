package online.fujinet.go.apple2

import android.content.Context
import java.io.File
import online.fujinet.go.apple2.core.Native

/**
 * Puts FujiNet's files where the native side expects them, under
 * filesDir/fujinet, where version 1 had them too:
 *
 *  - data/ belongs to the app: a new version replaces it whole, or an update
 *    would run new firmware on old web pages.
 *  - fnconfig.ini and SD/ belong to the user: only what is missing is added.
 *
 * A device that loses power while fnconfig.ini is written can be left with an
 * empty or a cut one. Without its [BOIP] section FujiNet waits on a serial port
 * and the machine never reaches it, so that section is put back.
 */
class RuntimeInstaller(private val context: Context) {

    fun install(): File {
        val root = context.filesDir
        moveRoms(File(root, "applewin/roms"), File(root, "roms"))
        val fujinet = File(root, "fujinet")
        val config = File(fujinet, "fnconfig.ini")
        if (config.isFile) repaired(config.readText())?.let { if (it.isEmpty()) config.delete() else config.writeText(it) }
        val stamp = File(fujinet, ".installed")
        @Suppress("DEPRECATION")
        val version = context.packageManager.getPackageInfo(context.packageName, 0)
            .let { "${it.versionName} ${it.lastUpdateTime} ${BuildConfig.FUJINET_COMMIT}" }
        if (config.isFile && stamp.isFile && stamp.readText() == version) return root

        val data = File(fujinet, "data")
        val fresh = File(fujinet, "data.new")
        fresh.deleteRecursively()
        copy("fujinet/data", fresh, replace = true)
        data.deleteRecursively()
        check(fresh.renameTo(data)) { "cannot install FujiNet's files" }
        copy("fujinet/fnconfig.ini", config, replace = false)
        copy("fujinet/SD", File(fujinet, "SD").apply { mkdirs() }, replace = false)
        stamp.writeText(version)
        return root
    }

    private fun copy(asset: String, dest: File, replace: Boolean) {
        val children = context.assets.list(asset).orEmpty()
        if (children.isNotEmpty()) {
            dest.mkdirs()
            children.forEach { copy("$asset/$it", File(dest, it), replace) }
        } else if (replace || !dest.exists()) {
            // An empty directory looks like a missing file here, and packages
            // hold none: anything else that fails is a real fault.
            val input = try { context.assets.open(asset) } catch (_: java.io.FileNotFoundException) { return }
            dest.parentFile?.mkdirs()
            input.use { from -> dest.outputStream().use { from.copyTo(it); if (asset.endsWith(".ini")) it.fd.sync() } }
        }
    }

    /** What version 1 kept in Android's own preferences; after [Native.create]. */
    fun migrateSettings() {
        if (Native.getInt("migrated", 0) != 0) return
        for ((key, value) in migrated(context.getSharedPreferences("fujiapple2", Context.MODE_PRIVATE).all))
            if (value is Int) Native.setInt(key, value) else Native.setStr(key, value as String)
        Native.setInt("migrated", 1)
        Native.flush()
    }

    companion object {
        /** Null when nothing is wrong with it, "" when nothing of it is left. */
        fun repaired(config: String): String? = when {
            "[BOIP]" in config -> null
            "[" !in config -> ""
            else -> config.trimEnd() + "\n\n[BOIP]\nenabled=1\nhost=127.0.0.1\nport=1985\n"
        }

        fun moveRoms(from: File, to: File) {
            to.mkdirs()
            for (file in from.listFiles().orEmpty()) if (!file.name.startsWith(".") && !File(to, file.name).exists()) file.renameTo(File(to, file.name))
        }

        /** Version 1's settings in this one's words: a name to a number or a text. */
        fun migrated(old: Map<String, *>): Map<String, Any> = buildMap {
            for (key in listOf("machine", "slot3", "slot4", "slot5", "slot7")) (old[key] as? String)?.let { put(key, it) }
            fun flag(from: String, to: String) { (old[from] as? Boolean)?.let { put(to, if (it) 1 else 0) } }
            flag("joystickDigital", "touch_digital")
            flag("joystickHaptics", "touch_haptics")
            flag("keyboardHaptics", "keyboard_haptics")
        }
    }
}
