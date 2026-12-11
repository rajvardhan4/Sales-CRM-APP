package com.salespipeline.dialer.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.R
import com.salespipeline.dialer.core.PhoneCheck
import com.salespipeline.dialer.core.Readiness
import com.salespipeline.dialer.core.Result
import com.salespipeline.dialer.data.RecordMode
import com.salespipeline.dialer.phone.PhoneRecordings
import com.salespipeline.dialer.recorder.RecorderState

/** Everything the check page shows about this phone. */
data class PhoneFacts(
    val model: String,
    val android: String,
    val dialerName: String,
    val googleDialer: Boolean,
    val missing: List<String>,
    val folders: List<PhoneRecordings.Folder>,
)

fun Result.words(): Pair<String, Tone> = when (this) {
    Result.NOT_TESTED -> "Not tested" to Tone.PLAIN
    Result.WORKS -> "Works" to Tone.GOOD
    Result.ONE_SIDE -> "One voice only" to Tone.WARN
    Result.SILENT -> "Silent" to Tone.BAD
    Result.NOT_FOUND -> "Not found" to Tone.BAD
    Result.FAILED -> "Failed" to Tone.BAD
    Result.NEEDS_ANSWER -> "Listen and answer" to Tone.INFO
}

/** The line on top of the dialer. */
fun Readiness.words(): Pair<String, Tone> = when (this) {
    Readiness.PHONE -> "Recorded by the phone" to Tone.GOOD
    Readiness.APP -> "Recorded by this app" to Tone.GOOD
    Readiness.APP_NOT_TESTED -> "App recorder on, not tested yet" to Tone.INFO
    Readiness.APP_OFF -> "Recorder is off. Tap to start" to Tone.BAD
    Readiness.NOT_CHECKED -> "Recording not checked yet" to Tone.WARN
    Readiness.NO_RECORDING -> "Calls are not recorded" to Tone.BAD
}

fun RecorderState.words(): Pair<String, Tone> = when (this) {
    RecorderState.Unsupported -> "Not on this phone" to Tone.PLAIN
    RecorderState.Off -> "Off" to Tone.WARN
    RecorderState.NeedsPairing -> "Not set up" to Tone.PLAIN
    RecorderState.Starting -> "Starting" to Tone.INFO
    RecorderState.Running -> "On" to Tone.GOOD
    is RecorderState.Failed -> "Did not start" to Tone.BAD
}

class CheckActions(
    val onGrant: () -> Unit, val onPhoneApp: () -> Unit, val onSetup: () -> Unit, val onStart: () -> Unit,
    val onStop: () -> Unit, val onMode: (RecordMode) -> Unit, val onShare: () -> Unit, val onDial: () -> Unit,
    val onCall: (Long) -> Unit,
)

@Composable
fun CheckScreen(facts: PhoneFacts, phone: Result, own: Result, recorder: RecorderState, mode: RecordMode, lastTest: Long?, onBack: () -> Unit, act: CheckActions) = Page("Phone check", onBack) {
    val advice = PhoneCheck.advice(phone, own, facts.googleDialer, recorder != RecorderState.Unsupported)
    Banner(advice.title, advice.text, if (advice.good) Tone.GOOD else Tone.INFO)
    if (facts.missing.isNotEmpty()) {
        Banner("Permission needed", "The check needs these permissions: " + facts.missing.joinToString(", ") + ".", Tone.WARN)
        MainButton("Allow permissions", onClick = act.onGrant)
    } else MainButton("Make a test call", icon = R.drawable.ic_call, onClick = act.onDial)
    if (lastTest != null) SoftButton("Open the last test call", Modifier.fillMaxWidth()) { act.onCall(lastTest) }

    Group("Phone's own recording", foot = when {
        facts.googleDialer -> "Google's dialer keeps its recordings to itself, so they cannot be read here."
        facts.folders.isEmpty() -> "Samsung: open the phone app → ⋮ → Settings → Record calls → turn on Auto record calls. Other phones use similar names."
        else -> null
    }) {
        Row2("Result of the test call") { phone.words().let { Badge2(it.first, it.second) } }
        facts.folders.take(3).forEach { Line(); Row2(if (it.count == 1) "1 earlier recording found" else "${it.count} earlier recordings found", it.name) }
        Line(); Row2("Open the phone app", facts.dialerName, onClick = act.onPhoneApp)
    }

    Group("App recorder", foot = if (recorder == RecorderState.Unsupported) "This needs Android 12 or newer." else "Only needed when the phone does not record by itself. Start it again after every phone restart.") {
        Row2("Result of the test call") { own.words().let { Badge2(it.first, it.second) } }
        Line(); Row2("Recorder") { recorder.words().let { Badge2(it.first, it.second) } }
        if (recorder is RecorderState.Failed) Text(recorder.message, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), fontSize = 14.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.error)
        when (recorder) {
            RecorderState.Unsupported -> {}
            RecorderState.NeedsPairing -> { Line(); Row2("Set up", "Once only, takes 2-3 minutes", onClick = act.onSetup) }
            RecorderState.Running -> { Line(); Row2("Turn off", onClick = act.onStop) }
            RecorderState.Starting -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> { Line(); Row2("Start", "Turn on Wireless debugging first", onClick = act.onStart); Line(); Row2("Show setup again", onClick = act.onSetup) }
        }
    }
    if (recorder != RecorderState.Unsupported) Group("Recording mode", foot = "Make a new test call after changing the mode.") {
        RecordMode.entries.forEachIndexed { i, m ->
            if (i > 0) Line()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row2(m.label, m.text, Modifier.weight(1f))
                RadioButton(m == mode, { act.onMode(m) }, Modifier.padding(end = 8.dp))
            }
        }
    }
    Group("This phone", foot = "The report never contains names or phone numbers.") {
        Row2(facts.model, facts.android)
        Line(); Row2("Share report", "Shows what works on this phone", onClick = act.onShare)
    }
}

@Composable
fun SetupScreen(state: RecorderState, waiting: Boolean, onBack: () -> Unit, onAbout: () -> Unit, onDeveloper: () -> Unit, onWait: () -> Unit, onManual: (Int, String) -> Unit) = Page("Set up app recorder", onBack) {
    if (state == RecorderState.Running) {
        Banner("The recorder is on", "Now make a test call and listen to the recording.", Tone.GOOD)
        MainButton("Done", onClick = onBack)
        return@Page
    }
    if (state == RecorderState.Starting) { Banner("Starting the recorder", "This can take 10-15 seconds.", Tone.INFO); LinearProgressIndicator(Modifier.fillMaxWidth()) }
    if (state is RecorderState.Failed) Banner("Did not start", state.message, Tone.BAD)
    Banner("Read this first", "This needs Developer options. Some banking and UPI apps may stop working while they are on, and the phone is a little less secure. Do this only on a separate phone used for calling.", Tone.WARN)
    Group("Step 1: Developer options", foot = "Tap Build number 7 times. Samsung: About phone → Software information → Build number. Skip this step if Developer options are already on.") {
        Row2("Open About phone", onClick = onAbout)
    }
    Group("Step 2: Wireless debugging", foot = "The phone must be on Wi-Fi. Find Wireless debugging in Developer options and turn it on. If asked, tick \"Always allow on this network\" and tap Allow. Then come back here.") {
        Row2("Open Developer options", onClick = onDeveloper)
    }
    Group("Step 3: Enter the code", foot = "This opens Settings. Tap Wireless debugging → Pair device with pairing code. A 6-digit code appears. Keep that screen open: pull down the notifications and type the code into the Sales Pipeline notification.") {
        Row2(if (waiting) "Waiting for the code" else "Open Settings and wait for the code", if (waiting) "Tap to open Settings again" else null, onClick = onWait)
    }
    var open by remember { mutableStateOf(false) }
    TextButton({ open = !open }, Modifier.heightIn(min = 48.dp)) { Text("Cannot type the code in the notification?") }
    if (open) {
        var port by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        val ok = (port.toIntOrNull() ?: 0) in 1024..65535 && code.length == 6
        Group("Type it here", foot = "Show Settings and this app side by side (split screen). The port is the number after the : in the IP address.") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(), label = { Text("Port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), label = { Text("6-digit code") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                MainButton("Connect", enabled = ok && state != RecorderState.Starting) { onManual(port.toInt(), code) }
            }
        }
    }
}
