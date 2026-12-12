package com.salespipeline.dialer.data

import android.content.Context
import androidx.core.content.edit
import com.salespipeline.dialer.core.Handshake

enum class RecordMode(val label: String, val text: String) {
    NORMAL("Standard", "Try this one first"),
    STEREO("Stereo", "When only one voice is heard"),
    SPLIT("Two lines", "Records each voice separately"),
}

class Prefs(context: Context) {
    private val p = context.getSharedPreferences("dialer", Context.MODE_PRIVATE)

    var recordMode: RecordMode
        get() = RecordMode.entries.firstOrNull { it.name == p.getString("mode", null) } ?: RecordMode.NORMAL
        set(v) = p.edit { putString("mode", v.name) }

    /** "SYSTEM", "LIGHT" or "DARK". */
    var theme: String
        get() = p.getString("theme", "SYSTEM").orEmpty()
        set(v) = p.edit { putString("theme", v) }

    /** Filled in at the next sign-in. The password is never kept. */
    var server: String
        get() = p.getString("server", "").orEmpty()
        set(v) = p.edit { putString("server", v) }
    var email: String
        get() = p.getString("email", "").orEmpty()
        set(v) = p.edit { putString("email", v) }

    /** The app's own recorder: wanted by the user, and how to reach it. */
    var ownRecorderOn: Boolean
        get() = p.getBoolean("own", false)
        set(v) = p.edit { putBoolean("own", v) }
    var paired: Boolean
        get() = p.getBoolean("paired", false)
        set(v) = p.edit { putBoolean("paired", v) }
    var recorderPort: Int
        get() = p.getInt("port", 0)
        set(v) = p.edit { putInt("port", v) }
    val recorderKey: String get() = p.getString("key", null) ?: Handshake.newKey().also { k -> p.edit(commit = true) { putString("key", k) } }
}
