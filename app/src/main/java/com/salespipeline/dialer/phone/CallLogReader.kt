package com.salespipeline.dialer.phone

import android.content.Context
import android.provider.CallLog
import com.salespipeline.dialer.core.PhoneNumbers
import com.salespipeline.dialer.data.CallEntry

/** Asks the phone's call log how long this one call was. Looks only at calls made after this call started. */
object CallLogReader {
    fun talkSeconds(context: Context, call: CallEntry): Int? = runCatching {
        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DURATION),
            "${CallLog.Calls.DATE} >= ? AND ${CallLog.Calls.TYPE} = ?",
            arrayOf((call.startedAt - 5000).toString(), CallLog.Calls.OUTGOING_TYPE.toString()),
            "${CallLog.Calls.DATE} ASC",
        )?.use { c ->
            while (c.moveToNext()) if (PhoneNumbers.same(c.getString(0).orEmpty(), call.number)) return c.getInt(1)
            null
        }
    }.getOrNull()
}
