package com.salespipeline.dialer.phone

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.salespipeline.dialer.App
import com.salespipeline.dialer.MainActivity
import com.salespipeline.dialer.R
import com.salespipeline.dialer.data.OwnProblem
import com.salespipeline.dialer.data.Stage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** Follows one call made from this app: records it if wanted, then reads its length and finds the phone's recording. */
class CallService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val app get() = application as App
    private var running = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        if (type != 0) startForeground(1, notification(), type) else startForeground(1, notification())
        val id = intent?.getLongExtra(EXTRA_ID, 0) ?: 0
        if (id != 0L) {
            running++
            scope.launch {
                try { follow(id) } catch (e: Exception) { Log.w(TAG, "follow failed", e) } finally {
                    app.calls.update(id) { it.copy(stage = Stage.DONE, endedAt = maxOf(it.endedAt, it.startedAt)) }
                    app.sender.callEnded(id)
                    if (--running == 0) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
                }
            }
        } else if (running == 0) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private suspend fun follow(id: Long) {
        val wanted = app.prefs.ownRecorderOn
        val ready = wanted && withContext(Dispatchers.IO) { app.recorder.ready() }
        if (wanted) app.calls.update(id) { it.copy(ownTried = true, ownMode = app.prefs.recordMode.label, ownProblem = if (ready) null else OwnProblem.RECORDER_OFF) }

        var over = false
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val ended = kotlinx.coroutines.CompletableDeferred<Unit>()
        val watch = CallWatch(this) { state ->
            if (state == TelephonyManager.CALL_STATE_OFFHOOK) started.complete(Unit)
            if (state == TelephonyManager.CALL_STATE_IDLE && started.isCompleted) ended.complete(Unit)
        }
        try {
            withTimeoutOrNull(60_000) { started.await() } ?: return // the call was never placed
            app.calls.update(id) { it.copy(stage = Stage.IN_CALL) }
            val recording: Job? = if (ready) scope.launch { record(id) { over } } else null
            ended.await()
            over = true
            app.calls.update(id) { it.copy(stage = Stage.SEARCHING, endedAt = System.currentTimeMillis()) }
            withTimeoutOrNull(120_000) { recording?.join() } // also packs the file; a long call takes a while
        } finally {
            over = true
            watch.close()
        }
        collect(id)
    }

    private suspend fun record(id: Long, over: () -> Boolean) = withContext(Dispatchers.IO) {
        val mode = app.prefs.recordMode
        val file = app.ownRecordings.newFile(id, mode)
        var error: String? = null
        // Some phones open the call's sound a moment after the call has started.
        repeat(5) {
            if (over()) return@repeat
            try {
                val r = app.recorder.client().record(mode.name, file, over)
                if (r.durationMs > 0) {
                    // From here on the sound is safe in the file. Whatever goes wrong now is repaired at the next app start.
                    runCatching { app.ownRecordings.finish(id, file, mode.label) }.onFailure { Log.w(TAG, "packing failed", it) }
                    return@withContext
                }
            } catch (e: IOException) {
                Log.w(TAG, "recording failed: $e")
                error = e.message
            }
            delay(700)
        }
        file.delete()
        app.calls.update(id) { it.copy(ownProblem = OwnProblem.NOT_STARTED, ownError = error) }
    }

    /** The call log and the phone's recording both appear a little after the call. */
    private suspend fun collect(id: Long) = withContext(Dispatchers.IO) {
        for (i in 1..6) {
            delay(1000)
            val sec = app.calls.get(id)?.let { CallLogReader.talkSeconds(app, it) } ?: continue
            app.calls.update(id) { it.copy(talkSec = sec) }
            break
        }
        val now = app.calls.get(id)
        val user = app.sessions.current()?.user
        val tries = when {
            now?.talkSec == 0 -> 1
            // A caller's recordings are not taken by the CRM: ask for the result soon, while the call is fresh.
            now?.crm?.test == false && user?.canSendRecordings == false -> 2
            now?.ownFile != null -> 8
            // Wait longer only where the phone is known to record by itself.
            app.calls.calls.value.any { it.phoneFile != null } || now?.crm?.test == true -> 20
            else -> 8
        }
        for (i in 1..tries) {
            val found = app.calls.get(id)?.let { app.phoneRecordings.find(it, app.calls.calls.value) }
            if (found != null) {
                app.calls.update(id) { it.copy(phoneFile = found) }
                delay(3000) // the phone may still be finishing the file
                app.calls.get(id)?.let { app.phoneRecordings.find(it, app.calls.calls.value) }?.let { f -> app.calls.update(id) { it.copy(phoneFile = f) } }
                break
            }
            delay(3000)
        }
    }

    private fun notification(): Notification = NotificationCompat.Builder(this, App.CH_CALL)
        .setSmallIcon(R.drawable.ic_call)
        .setContentTitle("Sales Pipeline")
        .setContentText("Following your call and its recording")
        .setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .build()

    companion object {
        private const val TAG = "SalesDialer"
        private const val EXTRA_ID = "id"
        fun start(context: Context, id: Long) = context.startForegroundService(Intent(context, CallService::class.java).putExtra(EXTRA_ID, id))
    }
}

/** Phone state (ringing, in a call, idle) on old and new Android versions. */
private class CallWatch(context: Context, private val onState: (Int) -> Unit) {
    private val phone = context.getSystemService(TelephonyManager::class.java)
    private var callback: Any? = null

    init {
        if (Build.VERSION.SDK_INT >= 31) {
            val c = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) = onState(state)
            }
            callback = c
            phone.registerTelephonyCallback(context.mainExecutor, c)
        } else {
            @Suppress("DEPRECATION") val l = object : PhoneStateListener() {
                @Deprecated("old Android") override fun onCallStateChanged(state: Int, number: String?) = onState(state)
            }
            callback = l
            @Suppress("DEPRECATION") phone.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
        }
    }

    fun close() {
        val c = callback
        if (Build.VERSION.SDK_INT >= 31 && c is TelephonyCallback) phone.unregisterTelephonyCallback(c)
        else if (c is PhoneStateListener) @Suppress("DEPRECATION") phone.listen(c, PhoneStateListener.LISTEN_NONE)
    }
}
