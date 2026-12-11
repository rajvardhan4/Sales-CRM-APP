package com.salespipeline.dialer.ui

import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.R
import com.salespipeline.dialer.core.Heard
import com.salespipeline.dialer.core.PhoneNumbers
import com.salespipeline.dialer.core.Step
import com.salespipeline.dialer.data.CallEntry
import com.salespipeline.dialer.data.Stage
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun clock(ms: Long): String = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
private fun day(ms: Long) = SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH).format(Date(ms))

private fun CallEntry.result(): Pair<String, Tone> = when {
    stage == Stage.CALLING -> "Calling" to Tone.INFO
    stage == Stage.IN_CALL -> "In call" to Tone.INFO
    stage == Stage.SEARCHING && talkSec == null -> "Looking for recording" to Tone.INFO
    talkSec == null -> "Unknown" to Tone.PLAIN
    talkSec == 0 -> "Not connected" to Tone.WARN
    else -> "Talked · ${clock(talkSec * 1000L)}" to Tone.GOOD
}

/** Where a call stands on its way to the CRM. */
fun CallEntry.crmWords(step: Step, sending: Boolean): Pair<String, Tone> = when (step) {
    Step.WAIT -> if (stage == Stage.SEARCHING) "Looking for the recording" to Tone.INFO else result()
    Step.KEEP -> (if (crm.test) "Test call" else "Only on this phone") to Tone.PLAIN
    Step.FIND_LEAD -> "Waiting to check the number" to Tone.INFO
    Step.ASK_LEAD -> "Not a lead yet" to Tone.WARN
    Step.ASK_RESULT -> "Result needed" to Tone.WARN
    Step.SEND_RECORDING -> (if (sending) "Sending the recording" else "Waiting to send") to Tone.INFO
    Step.SEND_RESULT -> "Waiting to send" to Tone.INFO
    Step.DONE -> if (crm.resultSent) "Saved in the CRM" to Tone.GOOD else if (crm.status == "done") recordingWords("done", crm.verdict) else ("Sent · " + recordingWords(crm.status, null).first.replaceFirstChar(Char::lowercase)) to Tone.GOOD
}

@Composable
fun CallsScreen(calls: List<CallEntry>, step: (CallEntry) -> Step, sending: Long, onOpen: (Long) -> Unit, onBack: () -> Unit, onDial: () -> Unit) = Page("Calls on this phone", onBack) {
    if (calls.isEmpty()) {
        Banner("No calls yet", "Calls you make with this app appear here, with their way into the CRM.", Tone.PLAIN)
        MainButton("Open dialer", icon = R.drawable.ic_dialpad, onClick = onDial)
    } else Group {
        calls.take(200).forEachIndexed { i, c ->
            if (i > 0) Line()
            val (text, tone) = c.crmWords(step(c), sending == c.id)
            Row2(c.crm.leadName ?: PhoneNumbers.pretty(c.number), "${day(c.startedAt)} · ${c.result().first}", onClick = { onOpen(c.id) }) { Badge2(text, tone) }
        }
    }
}

@Composable
fun CallScreen(
    c: CallEntry, step: Step, sending: Boolean, askHeard: Boolean, busy: Boolean, onBack: () -> Unit, onSearch: () -> Unit, onCall: () -> Unit, onDelete: () -> Unit,
    onPhoneHeard: (Heard) -> Unit, onOwnHeard: (Heard) -> Unit, onAnswer: () -> Unit, onSend: () -> Unit, onLead: (Long) -> Unit, onRecording: (Long) -> Unit,
) {
    var sure by remember { mutableStateOf(false) }
    Page(c.crm.leadName ?: PhoneNumbers.pretty(c.number), onBack) {
        val (text, tone) = c.result()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Badge2(text, tone); Text(day(c.startedAt), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val waiting = c.stage != Stage.DONE
        if (!waiting && !c.crm.test) Group("CRM") {
            c.crmWords(step, sending).let { (t, tn) -> Row2("Status", c.crm.problem.takeIf { step != Step.DONE }) { Badge2(t, tn) } }
            if (c.crm.leadId != null) { Line(); Row2("Open the lead", c.crm.leadName, onClick = { onLead(c.crm.leadId) }) }
            if (c.crm.recordingId != null) { Line(); Row2("Transcript and result", onClick = { onRecording(c.crm.recordingId) }) }
            if (step in setOf(Step.FIND_LEAD, Step.SEND_RECORDING, Step.SEND_RESULT)) { Line(); Row2("Send now", onClick = onSend) }
        }
        if (step == Step.ASK_RESULT) MainButton("Write the result", onClick = onAnswer)
        if (step == Step.ASK_LEAD) MainButton("Who is this?", onClick = onAnswer)
        if (c.connected && c.phoneFile == null && c.ownFile == null && !busy) Banner("This call was not recorded", "No recording was found on this phone. Write the result instead, then the CRM is still up to date.", Tone.WARN)
        Group("Phone's own recording", c.phoneFile?.let { "The phone keeps it in \"${it.folder.trimEnd('/')}\". This app only reads it." }) {
            val f = c.phoneFile
            if (f != null) {
                Player(f.uri, f.durationMs)
                if (askHeard || c.phoneHeard != null) Question(c.phoneHeard, onPhoneHeard) else Spacer(Modifier.height(10.dp))
            } else Row2(
                if (waiting || busy) "Looking…" else "Not found",
                when {
                    waiting || busy -> null
                    c.talkSec == 0 -> "The call was not connected."
                    else -> "Is automatic call recording on in the phone app? Google's dialer does not share its recordings."
                },
            )
            if (!waiting) { Line(); Row2(if (busy) "Looking…" else "Look again", onClick = if (busy) null else onSearch) }
        }
        Group("App recording") {
            val f = c.ownFile
            when {
                f != null -> {
                    if (f.silent) Row2("The recording is silent", "${f.mode} mode recorded no sound. Try another mode in Check.")
                    Player(Uri.fromFile(File(f.path)).toString(), f.durationMs)
                    if (askHeard || c.ownHeard != null) Question(c.ownHeard, onOwnHeard) else Spacer(Modifier.height(10.dp))
                }
                c.ownProblem != null -> Row2("Not recorded", c.ownProblem.text)
                c.ownTried -> Row2(if (waiting) "Recording…" else "Not recorded")
                else -> Row2("Off", "Turn on the app recorder in Check if the phone does not record by itself.")
            }
        }
        val over = c.stage == Stage.SEARCHING || c.stage == Stage.DONE
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton("Call again", Modifier.weight(1f), enabled = over, onClick = onCall)
            // A call that the CRM does not have yet cannot be removed by accident.
            if (step == Step.DONE || step == Step.KEEP) SoftButton("Remove", Modifier.weight(1f), danger = true) { sure = true }
        }
    }
    if (sure) AlertDialog(
        onDismissRequest = { sure = false },
        title = { Text("Remove this call?") },
        text = { Text("This removes it from this phone only, not from the CRM. The app recording of this call is deleted too. The phone's own recording stays on the phone.") },
        confirmButton = { TextButton({ sure = false; onDelete() }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ sure = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Question(answer: Heard?, onAnswer: (Heard) -> Unit) = Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("Whose voice do you hear?", fontSize = 15.sp, fontWeight = FontWeight.Medium)
    Heard.entries.chunked(2).forEach { pair ->
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { h ->
                val on = h == answer
                OutlinedButton(
                    { onAnswer(h) }, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    ),
                ) { Text((if (on) "✓ " else "") + h.label, fontSize = 14.sp, lineHeight = 18.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            }
        }
    }
}

@Composable
fun Player(uri: String, knownMs: Long) {
    val context = LocalContext.current
    var player by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(uri) { mutableStateOf(false) }
    var at by remember(uri) { mutableLongStateOf(0L) }
    var total by remember(uri, knownMs) { mutableLongStateOf(knownMs) }
    var broken by remember(uri) { mutableStateOf(false) }
    DisposableEffect(uri) { onDispose { player?.release(); player = null } }
    LaunchedEffect(playing) { while (playing) { player?.let { at = it.currentPosition.toLong() }; delay(200) } }

    fun toggle() {
        val p = player
        if (p != null) { if (playing) p.pause() else p.start(); playing = !playing; return }
        try {
            player = MediaPlayer().apply {
                setDataSource(context, Uri.parse(uri))
                setOnCompletionListener { playing = false; at = 0; it.seekTo(0) }
                prepare(); total = duration.toLong().coerceAtLeast(0); seekTo(at.toInt()); start()
            }
            playing = true
        } catch (e: Exception) { broken = true }
    }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledIconButton(::toggle, Modifier.size(48.dp), enabled = !broken) {
            Icon(painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play), if (playing) "Pause" else "Play")
        }
        Slider(
            value = at.coerceAtMost(total).toFloat(), onValueChange = { at = it.toLong() }, onValueChangeFinished = { player?.seekTo(at.toInt()) },
            valueRange = 0f..total.coerceAtLeast(1).toFloat(), modifier = Modifier.weight(1f).padding(horizontal = 10.dp), enabled = !broken,
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant),
        )
        Text("${clock(at)} / ${clock(total)}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (broken) Text("This recording does not open. It may have been deleted from the phone.", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
}
