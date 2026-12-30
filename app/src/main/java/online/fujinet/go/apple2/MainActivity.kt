package online.fujinet.go.apple2

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.concurrent.thread
import online.fujinet.go.apple2.core.Controls
import online.fujinet.go.apple2.core.Native
import online.fujinet.go.apple2.ui.Cap
import online.fujinet.go.apple2.ui.KeyCaps
import online.fujinet.go.apple2.ui.AppScreen
import online.fujinet.go.apple2.ui.Screen
import online.fujinet.go.apple2.ui.Ui

class MainActivity : ComponentActivity() {
    private lateinit var ui: Ui
    private lateinit var root: View
    private val audio by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private var wifi: WifiManager.WifiLock? = null
    /** Keys that went to the machine: a keysym and a character for each. */
    private val keysDown = HashMap<Int, Pair<Int, Int>>()

    private val roms = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) Session.run { Media.open(applicationContext, uris, Media.For.ROMS) }
    }
    private val sdFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) Session.run { Media.open(applicationContext, uris, Media.For.SD) }
    }
    private var drive = 0
    private val driveFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Session.run { Media.insert(applicationContext, uri, drive) }
    }
    private var exporting: File? = null
    private val exportFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val image = exporting
        if (uri != null && image != null) Session.run { Media.export(applicationContext, image, uri) }
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) SessionService.start(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == ACTION_SHUTDOWN) return shutdown()
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_MUSIC
        val tv = (getSystemService(UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        ui = Ui(
            tv = tv,
            // some TVs and boxes say that they have a touchscreen
            touch = packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) &&
                !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK),
            importRoms = { pick(Media.For.ROMS) { roms.launch(ANY) } },
            importToSd = { pick(Media.For.SD) { sdFiles.launch(ANY) } },
            openDisk = { pick(null) { drive = it; driveFile.launch(ANY) } },
            export = ::export,
            shutdown = ::shutdown,
        )
        SessionService.start(this)
        root = KeyRoot(this).also { root ->
            root.addView(ComposeView(this).apply { setContent { AppScreen(ui) } })
            setContentView(root)
            root.requestFocus()
        }
        if (Build.VERSION.SDK_INT >= 33 && savedInstanceState == null &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        thread { Media.dropFolder(applicationContext) }      // it must be there to be copied to
        savedInstanceState?.let { state -> drive = state.getInt("drive"); exporting = state.getString("exporting")?.let(::File) }
        if (savedInstanceState == null) openIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("drive", drive)
        outState.putString("exporting", exporting?.path)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_SHUTDOWN) shutdown() else { openIntent(intent); debugIntent(intent) }
    }

    override fun onStart() {
        super.onStart()
        if (!::ui.isInitialized) return
        Native.setVisible(true)
        focusAudio(true)
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        else @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.createWifiLock(mode, "fngoapple2")?.apply { setReferenceCounted(false); acquire() }
        debugIntent(intent)
    }

    override fun onStop() {
        if (::ui.isInitialized) {
            wifi?.release()
            letGo()
            Native.setVisible(false)
            Native.flush()
            focusAudio(false)
        }
        super.onStop()
    }

    private fun shutdown() {
        finishAndRemoveTask()
        SessionService.shutdown(this)
    }

    // ---- sound ---------------------------------------------------------------

    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener { change ->
                Native.setGain(when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> 1f
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> 0.25f
                    else -> 0f
                })
            }.build()
    }

    // The machine keeps running behind another screen, for the network's sake;
    // it is quiet there unless asked not to be.
    private fun focusAudio(visible: Boolean) {
        if (visible) { audio.requestAudioFocus(focus); Native.setGain(1f) }
        else if (!Prefs.soundBehind.on) { audio.abandonAudioFocusRequest(focus); Native.setGain(0f) }
    }

    // ---- files ---------------------------------------------------------------

    /** A file from another app, by "open with" or "share". */
    private fun openIntent(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java)
            else -> null
        } ?: return
        if (uri.scheme != "content") return
        ui.closeAll()
        Session.run { Media.open(applicationContext, listOf(uri)) }
    }

    /** What was put in the app's folder first, then the file picker. */
    private fun pick(want: Media.For?, launch: () -> Unit) = Session.run {
        if (want != null && Media.importLeft(applicationContext, want)) return@run
        runOnUiThread {
            if (!hasPicker(Intent.ACTION_OPEN_DOCUMENT) || runCatching(launch).isFailure)
                Session.say("This device has no file picker. See Help: On a TV")
        }
    }

    // Android TV answers for a file picker with a stub that has none
    private fun hasPicker(action: String): Boolean {
        val picker = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").resolveActivity(packageManager)
        return picker != null && !picker.packageName.endsWith(".frameworkpackagestubs")
    }

    /** Saves a disk image outside the app. */
    private fun export(image: File) {
        exporting = image
        if (!hasPicker(Intent.ACTION_CREATE_DOCUMENT) || runCatching { exportFile.launch(image.name) }.isFailure)
            Session.run { Media.exportToDropFolder(applicationContext, image) }
    }

    // ---- keys and pads ---------------------------------------------------------

    private fun letGo() {
        keysDown.forEach { (_, key) -> Native.key(key.first, key.second, false, false, false) }
        keysDown.clear()
        mouse.letGo()
        if (root.hasPointerCapture()) root.releasePointerCapture()
        Native.releaseAll()
        Native.padsRelease()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!::ui.isInitialized) return
        if (!hasFocus) letGo() else systemBars()
    }

    fun systemBars() {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val phone = resources.configuration.smallestScreenWidthDp < 600
        if (Prefs.fullscreen.on || ui.tv || (landscape && phone)) c.hide(WindowInsetsCompat.Type.systemBars())
        else c.show(WindowInsetsCompat.Type.systemBars())
    }

    /**
     * Holds the focus while a game plays, and so sees each key before Android
     * does: after a touch it would keep the first arrow or D-pad press for
     * itself, to leave touch mode.
     */
    private class KeyRoot(private val activity: MainActivity) : FrameLayout(activity) {
        /** A click on the picture gives a mouse to the IIgs, until Back. */
        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked != MotionEvent.ACTION_DOWN || !event.isFromSource(InputDevice.SOURCE_MOUSE) ||
                !activity.ui.gaming || !activity.ui.onPicture(event.x, event.y) || !Controls().look().iigs) return false
            requestPointerCapture()
            Session.say("The IIgs has the mouse. Back or Ctrl+End lets it go")
            return true
        }

        override fun onCapturedPointerEvent(event: MotionEvent) = activity.mouse.onEvent(event)

        init {
            isFocusableInTouchMode = true
            defaultFocusHighlightEnabled = false
        }

        override fun dispatchKeyEventPreIme(event: KeyEvent) =
            (activity.ui.gaming && activity.onGameKey(event)) || super.dispatchKeyEventPreIme(event)
    }

    /** Back to the game: the keys are its own again. */
    fun focusGame() = root.requestFocus()

    private val mouse = Mouse()

    @android.annotation.SuppressLint("RestrictedApi")     // it is Activity's own, hidden by androidx
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        (::ui.isInitialized && onGameKey(event)) || super.dispatchKeyEvent(event)

    private fun onGameKey(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        // Releases always get through: what was held when a screen opened must not stick.
        if (!ui.gaming && !ui.capturing && down) return false

        val pad = Pads.isPad(event.device)
        if (root.hasPointerCapture() && (event.keyCode == KeyEvent.KEYCODE_BACK ||
                (event.isCtrlPressed && event.keyCode == KeyEvent.KEYCODE_MOVE_END))
        ) {
            if (!down) { mouse.letGo(); root.releasePointerCapture() }
            return true
        }
        // The menu's button: a remote's or a pad's Back, or a pad's Guide.
        if (ui.gaming && (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_MENU ||
                (pad && event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE))
        ) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) ui.open(Screen.MENU)
            return true
        }
        if (pad && Pads.onKey(event)) return true
        // A TV passes on its own remote's keys pressed and let go at once, which
        // the machine, looking once a frame, could miss.
        if (!down && !late && ui.gaming && event.eventTime - event.downTime < SHORTEST_MS) {
            root.postDelayed({ late = true; try { onGameKey(event) } finally { late = false } }, SHORTEST_MS)
            return true
        }
        if (ui.capturing) return Keys.isKeyboard(event) && ui.captureKey(event)
        if (ui.gaming && remoteKey(event, down)) return true
        return Keys.isKeyboard(event) && onKeyboard(event, down)
    }

    private var late = false

    /** What a TV remote has besides its arrows and OK, which are the keyboard's
     *  arrows and Return: rewind is Escape, and Play brings up the keyboard. */
    private fun remoteKey(event: KeyEvent, down: Boolean): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_REWIND -> if (event.repeatCount == 0) Native.key(Keys.ESCAPE, 0, down, false, false)
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (!down) ui.open(Screen.KEYBOARD)
            else -> return false
        }
        return true
    }

    private fun onKeyboard(event: KeyEvent, down: Boolean): Boolean {
        if (down && event.repeatCount == 0) when {
            event.keyCode == KeyEvent.KEYCODE_F9 -> { ui.flip(Prefs.controls); return true }
            event.keyCode == KeyEvent.KEYCODE_F11 -> { Prefs.fullscreen.toggle(); systemBars(); return true }
            event.keyCode == KeyEvent.KEYCODE_F12 -> { ui.open(Screen.MENU); return true }
            event.isCtrlPressed && event.isShiftPressed && event.keyCode == KeyEvent.KEYCODE_H -> { ui.open(Screen.HELP); return true }
        }
        if (event.keyCode == KeyEvent.KEYCODE_CAPS_LOCK) {
            if (event.repeatCount == 0) KeyCaps.parse(Native.keyboard()).caps.firstOrNull { it.kind == Cap.LOCK }?.let { Native.keyboardPress(it.index, down) }
            return true
        }
        if (!down) {
            // the release of what its press sent, whatever Shift has done since
            val key = keysDown.remove(event.keyCode) ?: return false
            Native.key(key.first, key.second, false, event.isCtrlPressed, event.isShiftPressed)
            return true
        }
        val key = Keys.keysym(event) to Keys.unicode(event)
        if (key.first == 0 && key.second == 0) return false
        if (event.repeatCount > 0) {
            // the IIgs repeats a held key itself, and the others leave it to Android
            if (!Controls().look().iigs) keysDown[event.keyCode]?.let { Native.key(it.first, it.second, true, event.isCtrlPressed, event.isShiftPressed) }
            return event.keyCode in keysDown
        }
        keysDown[event.keyCode] = key
        Native.key(key.first, key.second, true, event.isCtrlPressed, event.isShiftPressed)
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        if (::ui.isInitialized && (ui.gaming || ui.capturing) && Pads.onMotion(event)) true
        else super.dispatchGenericMotionEvent(event)

    // For tests on a device, in debug builds only; disk is under filesDir:
    //   am start ... --es disk "0 x.2mg" | --ez power true | --es set key=value | --es screen MENU
    private fun debugIntent(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val set = intent.getStringExtra("set")
        val power = intent.getBooleanExtra("power", false)
        val disk = intent.getStringExtra("disk")
        listOf("set", "power", "disk").forEach(intent::removeExtra)
        intent.getStringExtra("screen")?.let { ui.open(Screen.valueOf(it)) }
        intent.removeExtra("screen")
        if (set != null || power || disk != null) lifecycleScope.launch {
            Session.state.first { it == Session.State.RUNNING || it == Session.State.NO_ROMS }
            set?.split(';')?.forEach { one ->
                val (k, v) = one.split('=', limit = 2)
                if (v.toIntOrNull() != null) Native.setInt(k, v.toInt()) else Native.setStr(k, v)
            }
            if (set != null) Session.restart()
            if (disk != null) Session.run { disk.split(' ', limit = 2).let { Media.insert(File(filesDir, it[1]), it[0].toInt()) } }
            if (power) Session.powerCycle()
        }
    }

    companion object {
        /** The least a key is held: a little over two of the machine's frames. */
        const val SHORTEST_MS = 40L
        private val ANY = arrayOf("*/*")
        const val ACTION_SHUTDOWN = "online.fujinet.go.apple2.SHUTDOWN"
    }
}
