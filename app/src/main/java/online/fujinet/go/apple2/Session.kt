package online.fujinet.go.apple2

import android.content.Context
import android.util.Log
import androidx.annotation.WorkerThread
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import online.fujinet.go.apple2.core.Machine
import online.fujinet.go.apple2.core.Native

/**
 * The one machine this process runs. It outlives every activity: the service
 * keeps the process, and the machine and FujiNet go on behind another screen.
 *
 * What can take time (starting, stopping, importing) runs in order on a worker
 * thread of its own, and reports through [state] and [messages].
 */
object Session {
    /** NO_ROMS: nothing is wrong, but no machine can start yet. */
    enum class State { STOPPED, STARTING, RUNNING, NO_ROMS, FAILED }

    private const val TAG = "apple2"
    private lateinit var app: Context
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "apple2-session") }
    private val scope = CoroutineScope(SupervisorJob() + worker.asCoroutineDispatcher())

    private val _state = MutableStateFlow(State.STOPPED)
    val state = _state.asStateFlow()

    /** Lines for the user: a pad connected, a disk would not go in. */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages = _messages.asSharedFlow()
    fun say(text: String) { if (text.isNotEmpty()) _messages.tryEmit(text) }

    /** Bumped when a setting that the UI shows has changed underneath it. */
    private val _changes = MutableStateFlow(0)
    val changes = _changes.asStateFlow()
    fun changed() { _changes.value++ }

    @Volatile var ready = false
        private set

    fun init(context: Context) {
        app = context.applicationContext
        // adb shell setprop log.tag.apple2perf VERBOSE, then start the app: a
        // line of frame, latency and sound figures every five seconds.
        if (Log.isLoggable("apple2perf", Log.VERBOSE)) kotlin.concurrent.thread(name = "apple2-perf", isDaemon = true) {
            while (true) {
                Thread.sleep(5000)
                if (Native.isRunning()) Log.v("apple2perf", Native.report())
            }
        }
    }

    fun start() = run { startNow() }

    @WorkerThread
    private fun startNow() {
        if (Native.isRunning()) { _state.value = State.RUNNING; return }
        _state.value = State.STARTING
        val installer = RuntimeInstaller(app)
        val root = installer.install()
        check(Native.create(root.path, root.path)) { "the session could not be made" }
        installer.migrateSettings()
        ready = true
        Pads.start(app)
        go(Native::start)
    }

    val romsFolder get() = File(Native.romsPath())
    val machine: String get() = if (ready) Native.getStr("machine", Machine.ENHANCED) else Machine.ENHANCED

    /** Starts the machine that was chosen, or one that has its ROMs. */
    @WorkerThread
    private fun go(start: () -> Boolean) {
        val available = Roms.available(romsFolder)
        if (available.isEmpty()) {
            Native.stop()
            _state.value = State.NO_ROMS
            changed()
            return
        }
        if (machine !in available) {
            say("$machine has no ROMs yet: this is the ${available[0]}")
            Native.setStr("machine", available[0])
        }
        if (machine == Machine.IIGS) {
            val rom = if (Native.getInt("iigs_rom", 1) == 3) Rom.IIGS_03 else Rom.IIGS_01
            if (!Roms.has(romsFolder, rom)) Native.setInt("iigs_rom", if (rom == Rom.IIGS_03) 1 else 3)
        }
        check(start()) { Native.lastError() }
        _state.value = State.RUNNING
        changed()
    }

    fun stop() = run {
        Native.stop()
        _state.value = State.STOPPED
    }

    /** Settings changed that only a new start applies. */
    fun restart() = run { restartNow() }

    @WorkerThread
    fun restartNow() {
        _state.value = State.STARTING
        go(Native::restart)
    }

    /** The power switch: FujiNet starts again too, and the machine boots CONFIG. */
    fun powerCycle() = run {
        if (!Native.isRunning()) return@run restartNow()
        Native.powerCycle()
    }

    /** Anything that may block, in order with the rest. */
    fun run(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                Log.e(TAG, "session", e)
                if (_state.value == State.STARTING) _state.value = State.FAILED
                say(e.message ?: e.toString())
            }
        }
    }
}
