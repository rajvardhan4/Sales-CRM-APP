package com.salespipeline.dialer

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import com.salespipeline.dialer.data.CallStore
import com.salespipeline.dialer.data.Prefs
import com.salespipeline.dialer.data.SessionStore
import com.salespipeline.dialer.net.CrmApi
import com.salespipeline.dialer.phone.OwnRecordings
import com.salespipeline.dialer.phone.PhoneRecordings
import com.salespipeline.dialer.recorder.RecorderControl
import com.salespipeline.dialer.sync.Sender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var prefs: Prefs private set
    lateinit var calls: CallStore private set
    lateinit var phoneRecordings: PhoneRecordings private set
    lateinit var ownRecordings: OwnRecordings private set
    lateinit var recorder: RecorderControl private set
    lateinit var sessions: SessionStore private set
    lateinit var api: CrmApi private set
    lateinit var sender: Sender private set

    override fun attachBaseContext(base: Context) = super.attachBaseContext(english(base))

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        calls = CallStore(this)
        phoneRecordings = PhoneRecordings(this)
        ownRecordings = OwnRecordings(calls)
        recorder = RecorderControl(this, prefs, scope)
        sessions = SessionStore(this)
        api = CrmApi(sessions)
        sender = Sender(this, calls, sessions, api, ownRecordings, scope)
        getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(CH_CALL, "Call in progress", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CH_SETUP, "Recorder setup", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CH_RESULT, "Call results", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
        recorder.refresh()
        scope.launch {
            calls.tidy()
            ownRecordings.recover()
            java.io.File(cacheDir, "play").deleteRecursively()
            sender.kick()
        }
        // Version 0.1 let the user pick a folder. That is gone, so the access is given back.
        contentResolver.persistedUriPermissions.forEach { contentResolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    companion object {
        const val CH_CALL = "call"
        const val CH_SETUP = "setup"
        const val CH_RESULT = "result"

        /** The app speaks English, whatever language the phone is set to (also in date pickers). */
        fun english(base: Context): Context = base.createConfigurationContext(Configuration(base.resources.configuration).apply { setLocale(Locale.ENGLISH) })
    }
}
