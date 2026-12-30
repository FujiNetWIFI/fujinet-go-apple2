package online.fujinet.go.apple2.ui

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import online.fujinet.go.apple2.MainActivity
import online.fujinet.go.apple2.Prefs
import online.fujinet.go.apple2.Session
import online.fujinet.go.apple2.core.Controls
import online.fujinet.go.apple2.core.Machine
import online.fujinet.go.apple2.core.Native

/** What the running machine tells the screen, looked at a few times a second. */
private data class Status(
    val line: String = "Starting…",
    val linked: Boolean = false,
    val pads: Int = 0,
    val iigs: Boolean = false,
    val paddles: Boolean = false,
    val running: Boolean = false,
)

private fun look(c: Controls): Status {
    c.look()
    val name = Session.machine
    val line = when {
        !c.running -> when (Session.state.value) {
            Session.State.STARTING -> "Starting…"
            Session.State.NO_ROMS -> "Needs its ROMs"
            else -> "Stopped"
        }
        c.slot == 0 -> "$name · no FujiNet card"
        c.linked -> name
        else -> "$name · FujiNet is not connected"
    }
    return Status(line, c.linked, Native.padCount(), c.iigs, c.paddles, c.running)
}

@Composable
fun AppScreen(ui: Ui) = AppTheme {
    val state by Session.state.collectAsState()
    val changes by Session.changes.collectAsState()
    var status by remember { mutableStateOf(Status()) }
    var message by remember { mutableStateOf("") }
    val activity = LocalContext.current as MainActivity

    LaunchedEffect(Unit) {
        var pads = 0
        val controls = Controls()
        while (true) {
            if (Session.ready) {
                val now = look(controls)
                if (now.pads != pads) {
                    pads = now.pads
                    Session.say(Native.padEvent())
                }
                status = now
                if (Native.fujinetEnded()) {
                    Session.say("FujiNet restarted itself")
                    Session.run { Native.fujinetRestart() }
                }
                val asked = Native.takeSysactions()
                if (asked and 1 != 0) Native.warmReset()
                if (asked and 2 != 0) Session.powerCycle()
            }
            delay(200)
        }
    }
    LaunchedEffect(state) { if (state == Session.State.NO_ROMS) ui.open(Screen.ROMS) }
    LaunchedEffect(Unit) { Session.messages.collect { message = it } }
    LaunchedEffect(message) { if (message.isNotEmpty()) { delay(4000); message = "" } }
    val orientation = LocalConfiguration.current.orientation
    LaunchedEffect(changes, orientation) { activity.systemBars() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        BoxWithConstraints(Modifier.fillMaxSize().then(if (ui.tv) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing))) {
            val portrait = maxHeight >= maxWidth
            val bars = !ui.tv && portrait
            Column(Modifier.fillMaxSize()) {
                if (bars) Toolbar(ui, status, changes)
                Game(ui, status, changes, Modifier.weight(1f).fillMaxWidth())
            }
            if (!bars && ui.touch) Row(Modifier.align(Alignment.TopEnd)) { Buttons(ui, status, changes, few = true) }
        }
        if (state == Session.State.FAILED) Text("The Apple II could not start. ${Native.lastError()}",
            Modifier.align(Alignment.TopCenter).padding(horizontal = 24.dp, vertical = 110.dp), color = Color.White)
        Screens(ui)
        if (message.isNotEmpty()) Text(
            message,
            Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 60.dp, vertical = 52.dp)
                .background(Color(0xE6242428), RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 10.dp),
            color = Color.White,
        )
    }
}

@Composable
private fun Buttons(ui: Ui, status: Status, changes: Int, few: Boolean) {
    @Composable fun Button(icon: ImageVector, name: String, on: Boolean = false, click: () -> Unit) =
        IconButton(click, Modifier.size(44.dp)) { Icon(icon, name, tint = if (on) Accent else if (few) Color(0xCCFFFFFF) else Color(0xFFD6D6DC)) }
    if (ui.touch) {
        val keyboard = remember(changes, ui.upright, Session.ready) { Session.ready && ui.shown(Prefs.keyboard) }
        val controls = remember(changes, ui.upright, Session.ready) { Session.ready && ui.shown(Prefs.controls) && !(keyboard && !ui.bothFit) }
        Button(Icons.Default.Keyboard, "Keyboard", keyboard) { if (Session.ready) ui.flip(Prefs.keyboard) }
        Button(Icons.Default.Gamepad, "Joystick", controls) { if (Session.ready) ui.flip(Prefs.controls) }
    }
    if (few) Button(Icons.Default.Menu, "Menu") { ui.open(Screen.MENU) }
    else {
        Button(Icons.Default.Save, "Disks") { ui.open(Screen.DISKS) }
        Button(Icons.Default.Public, "FujiNet configuration") {
            if (Native.webUiUrl().isEmpty() || !status.running) Session.say("FujiNet is not running here") else ui.open(Screen.WEB)
        }
    }
}

@Composable
private fun Toolbar(ui: Ui, status: Status, changes: Int) =
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ ui.open(Screen.MENU) }, Modifier.size(44.dp)) { Icon(Icons.Default.Menu, "Menu", tint = Color(0xFFD6D6DC)) }
        Box(Modifier.padding(horizontal = 6.dp).size(9.dp).background(if (status.linked) Accent else Color.Gray, CircleShape))
        Text(status.line, Modifier.weight(1f), color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.End) { Buttons(ui, status, changes, few = false) }
    }

/** The picture and the touch controls, in one coordinate system. */
@Composable
private fun Game(ui: Ui, status: Status, changes: Int, modifier: Modifier) = BoxWithConstraints(modifier) {
    val density = LocalDensity.current
    val dp = density.density
    val w = constraints.maxWidth.toFloat()
    val h = constraints.maxHeight.toFloat()
    val keys = remember(status.iigs, status.running, Session.ready) { if (Session.ready) KeyCaps.parse(Native.keyboard()) else null }
    val upright = Layout.upright(w, h, dp)
    val options = remember(status.iigs, status.paddles, changes, keys, upright, Session.ready) {
        val at = if (upright) 0 else 1
        if (!Session.ready || keys == null) LayoutOptions(controls = ui.touch, keyboard = ui.touch && upright) else LayoutOptions(
            controls = ui.touch && Prefs.controls[at].on,
            keyboard = ui.touch && Prefs.keyboard[at].on,
            paddles = status.paddles,
            bothPaddles = Prefs.bothPaddles.on,
            digital = Prefs.digital.on,
            ratio = Machine.ratio(tv = Native.getInt("aspect", 0) == 0, iigs = status.iigs),
            keysW = keys.width,
            keysH = keys.height,
            swapSides = Prefs.swapSides.on,
        )
    }
    val under = ui.screen == Screen.KEYBOARD
    val scene = remember(w, h, options, under) { if (under) Layout.remote(w, h, options) else Layout.compute(w, h, dp, options) }
    LaunchedEffect(upright) { ui.upright = upright }
    ui.bothFit = Layout.bothFit(w, h, dp, options)
    val p = scene.picture
    // A SurfaceView: its own layer, straight to the display.
    AndroidView(
        { context ->
            SurfaceView(context).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) = Native.setSurface(holder.surface)
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Native.setSurfaceSize(width, height)
                    override fun surfaceDestroyed(holder: SurfaceHolder) = Native.setSurface(null)
                })
            }
        },
        Modifier.offset { IntOffset(p.x.toInt(), p.y.toInt()) }
            .size(with(density) { p.w.toDp() }, with(density) { p.h.toDp() })
            .onGloballyPositioned { it.boundsInWindow().let { b -> ui.picture = Box(b.left, b.top, b.width, b.height) } },
    )
    if (ui.touch) AndroidView(
        { context -> ControlsView(context) },
        Modifier.fillMaxSize(),
        update = {
            it.scene = if (under) Scene(p) else scene
            if (keys != null) it.keys = if (scene.compact) keys.compact() else keys
            it.digital = options.digital
            it.onPlug = { Native.setControllerMode(if (options.paddles) 0 else 1); Session.changed() }
            it.onMode = { (if (options.paddles) Prefs.bothPaddles else Prefs.digital).toggle() }
            if (Session.ready) {
                it.haptics = Prefs.haptics.on
                it.keyHaptics = Prefs.keyHaptics.on
                it.trackpad = Prefs.trackpad.on
                it.showBindings = Prefs.showBindings.on
                it.platinum = Native.getInt("controller_model", 0) == 1
            }
        },
    )
}
