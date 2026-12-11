package com.salespipeline.dialer.recorder

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.salespipeline.dialer.data.Prefs
import io.github.muntashirakon.adb.AdbPairingRequiredException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

sealed interface RecorderState {
    /** Android 11 or older: the phone does not allow this way. */
    data object Unsupported : RecorderState
    data object Off : RecorderState
    data object NeedsPairing : RecorderState
    data object Starting : RecorderState
    data object Running : RecorderState
    data class Failed(val message: String) : RecorderState
}

/** Starts, finds and stops the app's own recorder. */
class RecorderControl(private val context: Context, private val prefs: Prefs, private val scope: CoroutineScope) {
    private val lock = Mutex()
    private val adb by lazy { Adb(context) }
    private val _state = MutableStateFlow<RecorderState>(if (supported) RecorderState.Off else RecorderState.Unsupported)
    val state = _state.asStateFlow()

    fun client() = RecorderClient(prefs.recorderPort, prefs.recorderKey)

    /** Looks whether the recorder is still there, for example after the app was closed or the phone restarted. */
    fun refresh() {
        if (supported) scope.launch { lock.withLock { _state.value = look() } }
    }

    private fun look(): RecorderState = when {
        client().isRunning() -> { prefs.ownRecorderOn = true; RecorderState.Running }
        !prefs.paired -> RecorderState.NeedsPairing
        else -> RecorderState.Off
    }

    /** Is it safe to ask for a recording now? Asked right before a call, so it must be quick. */
    fun ready(): Boolean = supported && prefs.ownRecorderOn && client().isRunning()

    suspend fun pair(host: String, port: Int, code: String): Boolean = lock.withLock {
        try {
            adb.pair(host, port, code)
            prefs.paired = true
            true
        } catch (e: Exception) {
            Log.w(TAG, "pairing failed: $e")
            false
        }
    }

    fun start() {
        if (supported) scope.launch { startNow() }
    }

    suspend fun startNow(): Boolean = lock.withLock {
        _state.value = RecorderState.Starting
        _state.value = try { launchRecorder() } catch (e: Exception) { explain(e) }
        if (_state.value == RecorderState.Running) prefs.ownRecorderOn = true
        _state.value == RecorderState.Running
    }

    fun stop() {
        prefs.ownRecorderOn = false
        scope.launch { lock.withLock { client().quit(); _state.value = look() } }
    }

    private fun launchRecorder(): RecorderState {
        if (client().isRunning()) return RecorderState.Running
        if (!debuggingOn()) return RecorderState.Failed("Wireless debugging is off. Turn it on in Developer options while the phone is on Wi-Fi.")
        try {
            if (!adb.isConnected && !adb.connectTls(context, 12_000)) return RecorderState.Failed("Could not connect to wireless debugging. Try again.")
            val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
            prefs.recorderPort = port
            shell(command(port))
            repeat(30) {
                Thread.sleep(400)
                if (client().isRunning()) return RecorderState.Running
            }
            Log.w(TAG, "recorder did not start: ${shell("cat $LOG")}")
            return RecorderState.Failed("The app recorder did not start on this phone.")
        } finally {
            runCatching { adb.disconnect() }
        }
    }

    /** Everything in the command comes from this app itself (its own path, a random key, a port number). */
    private fun command(port: Int): String {
        val apk = context.applicationInfo.sourceDir
        // The recorder must outlive the debugging connection: own session (setsid) and, where allowed, own process group.
        return "pkill $NAME; for g in /dev/cg2_bpf /sys/fs/cgroup /acct; do echo \$\$ > \$g/cgroup.procs; done 2>/dev/null; " +
            "export CLASSPATH='$apk' SALES_DIALER_KEY='${prefs.recorderKey}'; " +
            "setsid app_process / --nice-name=$NAME com.salespipeline.dialer.shell.RecorderMain $port </dev/null >$LOG 2>&1 & sleep 0.3"
    }

    /**
     * Runs a command and returns what it printed. Reads only up to our own end mark: the connection itself stays open for
     * as long as a program started by the command is alive, and the recorder lives on.
     */
    private fun shell(command: String): String {
        val stream = adb.openStream("shell:$command; echo $END")
        val guard = thread(isDaemon = true) { try { Thread.sleep(8000); stream.close() } catch (_: Exception) {} }
        val text = StringBuilder()
        try {
            val input = stream.openInputStream()
            val part = ByteArray(1024)
            while (END !in text && text.length < 4000) {
                val n = input.read(part)
                if (n < 0) break
                text.append(String(part, 0, n))
            }
        } catch (_: IOException) { // closed: keep what arrived
        } finally {
            guard.interrupt()
            runCatching { stream.close() }
        }
        return text.toString().substringBefore(END).trim()
    }

    private fun debuggingOn() = Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1

    private fun explain(e: Exception): RecorderState {
        Log.w(TAG, "start failed", e)
        return when (e) {
            is AdbPairingRequiredException -> { prefs.paired = false; RecorderState.NeedsPairing }
            is InterruptedException -> RecorderState.Failed("Wireless debugging was not found. Is the phone on Wi-Fi? Turn wireless debugging off and on again.")
            else -> RecorderState.Failed("Could not connect. Turn wireless debugging off and on again, then retry.")
        }
    }

    companion object {
        val supported = Build.VERSION.SDK_INT >= 31
        private const val TAG = "SalesDialer"
        private const val NAME = "sdialer_rec"
        private const val END = "sdialer-end"
        private const val LOG = "/data/local/tmp/sdialer_rec.log"
    }
}
