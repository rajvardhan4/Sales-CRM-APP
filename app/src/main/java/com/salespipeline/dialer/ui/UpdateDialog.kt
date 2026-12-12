package com.salespipeline.dialer.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.salespipeline.dialer.BuildConfig
import com.salespipeline.dialer.net.Release
import com.salespipeline.dialer.net.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Looks for a new version when the app opens (and every few hours while it is used), and runs the download. */
class UpdateModel(private val context: Context, private val scope: CoroutineScope) {
    var offer by mutableStateOf<Release?>(null); private set
    var progress by mutableStateOf<Float?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    var needsAllow by mutableStateOf(false); private set
    private var lastCheck = 0L
    private var later: Long? = null

    // Once per app start, so a screen rotation during the install never removes the file the installer is reading.
    init { if (!cleaned) { cleaned = true; Updates.folder(context).deleteRecursively() } }
    private companion object { var cleaned = false }

    /** On open and on return to the app; at most every 3 hours. */
    fun checkIfDue() { if (System.currentTimeMillis() - lastCheck > 3 * 3600_000L) check(manual = false) }

    fun check(manual: Boolean) {
        lastCheck = System.currentTimeMillis()
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Updates.check() } }
            r.onSuccess { found ->
                if (found != null && (manual || found.code != later)) { offer = found; problem = null }
                else if (manual) say("You have the newest version (${BuildConfig.VERSION_NAME}).")
            }.onFailure { if (manual) say("Could not check for updates. Check the internet and try again.") }
        }
    }

    fun later() { later = offer?.code; offer = null; problem = null; needsAllow = false }

    fun update() {
        val r = offer ?: return
        if (!Updates.canInstall(context)) {
            needsAllow = true
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        needsAllow = false; problem = null; progress = 0f
        scope.launch {
            val done = withContext(Dispatchers.IO) { runCatching { Updates.download(context, r) { p -> scope.launch { progress = p } } } }
            done.onSuccess { file ->
                runCatching { Updates.install(context, file) }.onSuccess { progress = null; offer = null }.onFailure { progress = null; problem = it.message ?: "The update could not start." }
            }.onFailure { progress = null; problem = it.message ?: "The download did not work. Try again." }
        }
    }

    private fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}

@Composable
fun UpdateDialog(m: UpdateModel) {
    val r = m.offer ?: return
    val busy = m.progress != null
    AlertDialog(
        onDismissRequest = { if (!busy) m.later() },
        properties = DialogProperties(dismissOnClickOutside = !busy, dismissOnBackPress = !busy),
        title = { Text("Update available") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Version ${r.name} is ready. You have ${BuildConfig.VERSION_NAME}. Your login and calls stay.", fontSize = 15.sp, lineHeight = 21.sp)
                if (r.notes.isNotBlank()) Text(r.notes, fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                m.progress?.let { p ->
                    LinearProgressIndicator({ p }, Modifier.fillMaxWidth())
                    Text("Downloading… ${(p * 100).toInt()}%", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (m.needsAllow) Text("Turn on \"Allow from this source\" for Sales Pipeline, come back, then tap Update again. Only needed once.", fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.primary)
                m.problem?.let { Text(it, fontSize = 14.sp, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button(m::update, enabled = !busy) { Text(if (busy) "Downloading…" else if (m.problem != null) "Try again" else "Update") } },
        dismissButton = { if (!busy) TextButton(m::later) { Text("Later") } },
    )
}
