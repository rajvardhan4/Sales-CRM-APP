package com.salespipeline.dialer.sync

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.salespipeline.dialer.App
import com.salespipeline.dialer.MainActivity
import com.salespipeline.dialer.R

object Notes {
    private const val ID = 10

    /** No name and no number: notifications are visible on the locked screen. */
    fun askResult(context: Context) {
        if (MainActivity.visible) return
        val open = PendingIntent.getActivity(context, 2, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            context.getSystemService(NotificationManager::class.java).notify(
                ID,
                NotificationCompat.Builder(context, App.CH_RESULT).setSmallIcon(R.drawable.ic_call).setContentTitle("Your last call needs an answer")
                    .setContentText("It takes one tap.").setAutoCancel(true).setContentIntent(open).build(),
            )
        }
    }

    fun clear(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}
