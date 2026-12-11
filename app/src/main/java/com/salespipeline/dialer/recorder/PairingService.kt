package com.salespipeline.dialer.recorder

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.salespipeline.dialer.App
import com.salespipeline.dialer.MainActivity
import com.salespipeline.dialer.R
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The pairing code is shown in the phone's settings and disappears when the user leaves that screen. So the code is
 * typed into a notification, which can be opened on top of the settings.
 */
class PairingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var finder: AdbMdns? = null
    private var host: String? = null
    private var port = 0
    private var working = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val typed = intent?.let { RemoteInput.getResultsFromIntent(it) }?.getCharSequence(REPLY)?.toString()
        show(if (port > 0) askForCode() else waiting())
        if (typed != null) use(typed) else if (finder == null) search()
        return START_NOT_STICKY
    }

    private fun search() {
        finder = AdbMdns(applicationContext, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { address, found ->
            scope.launch {
                if (working) return@launch
                if (found > 0 && address != null) { host = address.hostAddress; port = found } else port = 0
                show(if (port > 0) askForCode() else waiting())
            }
        }.also { it.start() }
        scope.launch {
            delay(10 * 60_000L)
            if (!working) finish("Pairing timed out. Start it again from the app.")
        }
    }

    private fun use(typed: String) {
        val code = typed.filter(Char::isDigit)
        val h = host
        if (working || h == null || port <= 0) return
        if (code.length != 6) return show(askForCode("The code has 6 digits. Type it again."))
        working = true
        show(note("Connecting…", "Please wait."))
        scope.launch(Dispatchers.IO) {
            val recorder = (application as App).recorder
            if (recorder.pair(h, port, code)) {
                val ok = recorder.startNow()
                finish(if (ok) "The app recorder is on. Open the app and make a test call." else "Paired, but the recorder did not start. Open the app and tap Start.")
            } else {
                working = false
                show(askForCode("The code was wrong or has changed. Look for the new code in Settings."))
            }
        }
    }

    private fun finish(text: String) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).notify(RESULT_ID, note("Sales Pipeline", text, ongoing = false))
        stopSelf()
    }

    override fun onDestroy() { runCatching { finder?.stop() }; scope.cancel(); super.onDestroy() }

    private fun show(n: Notification) {
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(ID, n)
    }

    private fun waiting() = note("Waiting for the pairing code", "In Settings, open Wireless debugging and tap Pair device with pairing code.")

    private fun askForCode(text: String = "Type the 6-digit code shown in Settings here."): Notification {
        val reply = PendingIntent.getForegroundService(
            this, 1, Intent(this, PairingService::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
        )
        val input = RemoteInput.Builder(REPLY).setLabel("6-digit code").build()
        return builder("Enter the pairing code", text)
            .addAction(NotificationCompat.Action.Builder(R.drawable.ic_check, "Enter code", reply).addRemoteInput(input).build())
            .build()
    }

    private fun note(title: String, text: String, ongoing: Boolean = true) = builder(title, text, ongoing).build()

    private fun builder(title: String, text: String, ongoing: Boolean = true) = NotificationCompat.Builder(this, App.CH_SETUP)
        .setSmallIcon(R.drawable.ic_phone).setContentTitle(title).setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setOngoing(ongoing).setAutoCancel(!ongoing)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))

    companion object {
        private const val ID = 2
        private const val RESULT_ID = 3
        private const val REPLY = "code"
        fun start(context: Context) = context.startForegroundService(Intent(context, PairingService::class.java))
        fun stop(context: Context) = context.stopService(Intent(context, PairingService::class.java))
    }
}
