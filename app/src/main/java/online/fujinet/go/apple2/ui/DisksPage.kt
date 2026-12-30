package online.fujinet.go.apple2.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import online.fujinet.go.apple2.Media
import online.fujinet.go.apple2.Session
import online.fujinet.go.apple2.core.Machine
import online.fujinet.go.apple2.core.Native
import online.fujinet.go.apple2.core.Options

@Composable
fun DisksPage(ui: Ui) = Page(ui, "Disks", help = "disks") {
    val changes by Session.changes.collectAsState()
    val context = LocalContext.current
    val images = remember(changes) { Media.images(Media.diskFolder(context)) }
    val onSd = remember(changes) { Media.images(Media.sdFolder(context)) }
    var drive by remember { mutableStateOf(-1) }
    var gone by remember { mutableStateOf<File?>(null) }

    @Composable fun Image(image: File, note: String) = Item(image.name, note, end = {
        Row {
            IconButton({ ui.export(image) }) { Icon(Icons.Default.SaveAlt, "Save a copy of ${image.name}", tint = Dim) }
            IconButton({ if (Media.driveOf(image) < 0) gone = image else Session.say("Take it out of its drive first") }) {
                Icon(Icons.Default.Delete, "Delete ${image.name}", tint = Dim)
            }
        }
    }) { ui.export(image) }

    Heading("FujiNet's SD folder")
    Item("Import disks to SD…", "Then boot them from CONFIG, host SD. .dsk .do .po .2mg .nib .woz .hdv, or a .zip of them", Icons.Default.SdCard, first = true) {
        ui.closeAll(); ui.importToSd()
    }
    for (image in onSd) Image(image, size(image))

    Heading("Apple IIgs drives")
    if (Session.machine != Machine.IIGS) Text("For the Apple IIgs, in Settings: its own drives, beside the disks that FujiNet mounts.",
        Modifier.padding(horizontal = 14.dp), color = Dim)
    else for (i in 0 until Machine.DRIVES) {
        val file = remember(changes) { Native.iigsDisk(i) }
        Item(Options.DRIVES.names[i], if (file.isEmpty()) "Empty" else File(file).name, end = {
            if (file.isNotEmpty()) IconButton({ Media.eject(i) }) { Icon(Icons.Default.Eject, "Eject ${Options.DRIVES.names[i]}", tint = Dim) }
        }) { drive = i }
    }
    if (images.isNotEmpty()) {
        Heading("Disks for those drives")
        for (image in images) Image(image, Media.driveOf(image).let { if (it >= 0) "In ${Options.DRIVES.names[it]}" else size(image) })
    }

    val into = drive
    if (into >= 0) AlertDialog(
        onDismissRequest = { drive = -1 },
        title = { Text(Options.DRIVES.names[into]) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Item("Open a file…", "A copy is kept in the app, and what the IIgs writes goes into it", Icons.Default.FileOpen, first = true) {
                    drive = -1; ui.closeAll(); ui.openDisk(into)
                }
                for (image in images) Item(image.name, size(image)) { drive = -1; Session.run { Media.insert(image, into) } }
            }
        },
        confirmButton = { TextButton({ drive = -1 }) { Text("Cancel") } },
    )
    gone?.let { image ->
        AlertDialog(
            onDismissRequest = { gone = null },
            title = { Text("Delete ${image.name}?") },
            text = { Text("With everything the machine has written to it. A copy saved outside the app stays.") },
            confirmButton = { TextButton({ gone = null; Media.remove(image) }) { Text("Delete") } },
            dismissButton = { TextButton({ gone = null }) { Text("Cancel") } },
        )
    }
}

private fun size(image: File) = (image.length() / 1024).let { if (it >= 10 * 1024) "${it / 1024} MB" else "$it KB" }
