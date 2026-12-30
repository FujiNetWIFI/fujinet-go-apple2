package online.fujinet.go.apple2.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import online.fujinet.go.apple2.Media
import online.fujinet.go.apple2.Rom
import online.fujinet.go.apple2.Roms
import online.fujinet.go.apple2.Session
import online.fujinet.go.apple2.core.Native

/** What there is of each machine's ROMs. The first page of a new install. */
@Composable
fun RomsPage(ui: Ui) = Page(ui, "ROMs", help = "roms") {
    val changes by Session.changes.collectAsState()
    val state by Session.state.collectAsState()
    val folder = Session.romsFolder
    val context = LocalContext.current
    if (state == Session.State.NO_ROMS) Text(
        "Apple's ROMs are not part of this app. Import your own to start: for the Enhanced //e its system ROM (16K) and video ROM (4K), " +
            "for the Apple IIgs ROM 01 (128K) or ROM 03 (256K).",
        Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
    Item("Import ROMs…", "One file or many, any names, or a .zip. Each is known by what is in it", Icons.Default.FileOpen, first = true) { ui.closeAll(); ui.importRoms() }
    if (ui.tv) Text("With no file picker, copy the files to ${Media.dropFolder(context)?.path} first, then choose Import ROMs. See Help: On a TV.",
        Modifier.padding(horizontal = 14.dp, vertical = 4.dp), color = Dim)

    Heading("Machines")
    for (machine in Roms.SETS.keys) {
        val missing = remember(changes) { Roms.missing(folder, machine) }
        Item(machine, when {
            missing.isEmpty() -> if (machine == Session.machine) "Ready, and chosen" else "Ready"
            missing[0] == Rom.IIGS_01 -> "Needs ROM 01 or ROM 03"
            else -> "Needs: " + missing.joinToString { it.title }
        }, enabled = missing.isEmpty(), end = {
            if (missing.isEmpty()) Icon(Icons.Default.CheckCircle, null, tint = Accent)
        }) { if (machine != Session.machine) { Native.setStr("machine", machine); Session.restart() }; ui.closeAll() }
    }
    Heading("Cards")
    for (rom in Roms.CARDS) {
        val there = remember(changes) { Roms.has(folder, rom) }
        Item(rom.title, if (there) "Imported" else if (rom == Rom.DISK2) "Not imported. FujiNet's disks do not need it" else "Not imported: needed for Mouse in slot 4",
            enabled = there)
    }
}
