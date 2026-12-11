package com.salespipeline.dialer

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.salespipeline.dialer.core.Lead
import com.salespipeline.dialer.core.PhoneCheck
import com.salespipeline.dialer.core.PhoneNumbers
import com.salespipeline.dialer.core.Readiness
import com.salespipeline.dialer.core.Report
import com.salespipeline.dialer.core.Result
import com.salespipeline.dialer.core.Step
import com.salespipeline.dialer.data.CallEntry
import com.salespipeline.dialer.data.Delivery
import com.salespipeline.dialer.data.RecordMode
import com.salespipeline.dialer.phone.CallService
import com.salespipeline.dialer.phone.PhoneRecordings
import com.salespipeline.dialer.recorder.PairingService
import com.salespipeline.dialer.recorder.RecorderState
import com.salespipeline.dialer.sync.Notes
import com.salespipeline.dialer.sync.Sender
import com.salespipeline.dialer.sync.step
import com.salespipeline.dialer.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Tab(val label: String, val icon: Int) {
    HOME("Home", R.drawable.ic_home), LEADS("Leads", R.drawable.ic_person), DIAL("Dial", R.drawable.ic_dialpad), CALLS("Calls", R.drawable.ic_history), MORE("More", R.drawable.ic_more)
}

class MainActivity : ComponentActivity() {
    private val app get() = application as App
    private var resumes by mutableIntStateOf(0)
    private var asked = false

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        resumes++
        // Android stops asking after two refusals: then only the settings page helps.
        if (asked && missing().isNotEmpty() && missing().none { shouldShowRequestPermissionRationale(it.first) }) {
            say("Turn on the permissions here"); open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        asked = true
    }

    override fun attachBaseContext(base: Context) = super.attachBaseContext(App.english(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { DialerTheme { Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) { Screen() } } }
    }

    override fun onResume() {
        super.onResume()
        visible = true; resumes++
        app.recorder.refresh(); app.sender.kick()
        if (app.sessions.current() != null) app.scope.launch { runCatching { app.api.refresh() } }
    }

    override fun onPause() { visible = false; super.onPause() }

    private fun askPermissions() = permissions.launch(wanted().map { it.first }.toTypedArray())

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Screen() {
        val scope = rememberCoroutineScope()
        val session by app.sessions.session.collectAsState()
        val message by app.sessions.message.collectAsState()
        val allCalls by app.calls.calls.collectAsState()
        val recorder by app.recorder.state.collectAsState()
        val sending by app.sender.sending.collectAsState()
        val attention by app.sender.attention.collectAsState()

        var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
        /** Pages on top of the tab: "lead/5", "call/17…", "check", "setup", "dial", "ask", "reports". */
        var pages by rememberSaveable { mutableStateOf(listOf<String>()) }
        fun go(page: String) { if (pages.lastOrNull() != page) pages = pages + page }
        val back = { pages = pages.dropLast(1) }

        var number by rememberSaveable { mutableStateOf("") }
        var testNumber by rememberSaveable { mutableStateOf("") }
        var pairing by rememberSaveable { mutableStateOf(false) }
        var answer by rememberSaveable { mutableLongStateOf(0L) }
        var recording by rememberSaveable { mutableLongStateOf(0L) }
        var mode by remember { mutableStateOf(app.prefs.recordMode) }
        var searching by remember { mutableStateOf(false) }
        var unrecorded by remember { mutableStateOf<Plan?>(null) }

        val s = session
        val user = s?.user
        val leads = remember(s?.account) { LeadsModel(app.api, scope) }
        val ask = remember(s?.account) { AskModel(app.api, scope) }
        // Calls of another login on this phone are nobody else's business.
        val calls = remember(allCalls, s?.account) { allCalls.filter { it.crm.account == null || it.crm.account == s?.account } }
        val steps = remember(calls, user) { calls.associate { it.id to it.step(calls, user) } }
        fun step(c: CallEntry) = steps[c.id] ?: Step.WAIT
        val unsent = calls.count { step(it) in Sender.AUTOMATIC }
        val needs = calls.count { step(it) in Sender.ASK }

        val folders by produceState(emptyList<PhoneRecordings.Folder>(), resumes, calls.firstOrNull()?.phoneFile) { value = withContext(Dispatchers.IO) { app.phoneRecordings.callFolders() } }
        val facts = remember(resumes, folders) { readFacts(folders) }
        val checked = remember(calls) { calls.map { it.checked() } }
        val phone = PhoneCheck.phoneRecording(checked)
        val own = PhoneCheck.ownRecording(checked)
        val ready = PhoneCheck.readiness(phone, own, recorder == RecorderState.Running, app.prefs.ownRecorderOn, recorder != RecorderState.Unsupported)

        fun dial(p: Plan, anyway: Boolean = false) {
            if (ready == Readiness.APP_OFF && !anyway && PhoneNumbers.isCallable(p.number)) { unrecorded = p; return }
            val id = place(p, s?.account) ?: return
            if (p.test) { testNumber = ""; pages = pages.filter { it == "check" }; go("call/$id") } else { number = ""; if (p.leadId == null) { pages = emptyList(); tab = Tab.CALLS } }
        }
        fun dial(l: Lead) = dial(Plan(l.phone.orEmpty(), l.id, l.name))

        LaunchedEffect(s?.account) { if (s == null) pages = pages.filter { it == "check" } else if (missing().isNotEmpty() && !asked) askPermissions() }
        LaunchedEffect(s?.account, resumes) { if (s != null) app.sender.followStatus() }
        // The call is over and has no usable recording: ask right away, once.
        LaunchedEffect(attention, resumes) { if (attention != 0L) { answer = attention; app.sender.attention.value = 0; Notes.clear(this@MainActivity) } }
        BackHandler(pages.isNotEmpty() || (s != null && tab != Tab.HOME)) { if (pages.isNotEmpty()) back() else tab = Tab.HOME }

        val page = pages.lastOrNull()
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (s != null) NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(t == tab, { tab = t; pages = emptyList() }, {
                            BadgedBox({ if (t == Tab.CALLS && needs > 0) Badge { Text("$needs") } }) { Icon(painterResource(t.icon), null) }
                        }, label = { Text(t.label, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer, selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary,
                            ))
                    }
                }
            },
        ) { space ->
            Box(Modifier.fillMaxSize().padding(bottom = space.calculateBottomPadding())) {
                val call = page?.takeIf { it.startsWith("call/") }?.substringAfter('/')?.toLongOrNull()?.let { id -> calls.firstOrNull { it.id == id } }
                when {
                    page == "setup" -> SetupScreen(
                        recorder, pairing, onBack = back,
                        onAbout = { open(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) },
                        onDeveloper = { open(developerOptions()) },
                        onWait = { pairing = true; PairingService.start(this@MainActivity); open(developerOptions()) },
                        onManual = { port, code ->
                            scope.launch(Dispatchers.IO) {
                                if (app.recorder.pair("127.0.0.1", port, code)) { PairingService.stop(this@MainActivity); app.recorder.startNow() }
                                else withContext(Dispatchers.Main) { say("Not connected. Check the new code and port in Settings.") }
                            }
                        },
                    )
                    page == "check" -> CheckScreen(
                        facts, phone, own, recorder, mode, calls.firstOrNull { it.crm.test }?.id, back,
                        CheckActions(
                            onGrant = { askPermissions() }, onPhoneApp = { openPhoneApp() }, onSetup = { go("setup") }, onStart = { app.recorder.start() }, onStop = { app.recorder.stop() },
                            onMode = { mode = it; app.prefs.recordMode = it }, onShare = { share(facts, calls, phone, recorder) }, onDial = { go("dial") }, onCall = { go("call/$it") },
                        ),
                    )
                    page == "dial" -> DialerScreen(
                        testNumber, { if (PhoneNumbers.digits(it).length <= PhoneNumbers.MAX_DIGITS) testNumber = it }, "Test call: stays on this phone", Tone.INFO, null, {}, onRecorder = back,
                        onCall = { dial(Plan(testNumber, test = true)) },
                    )
                    call != null -> CallScreen(
                        call, step(call), sending == call.id, call.crm.test || (phone == Result.NEEDS_ANSWER && call.phoneFile != null) || (own == Result.NEEDS_ANSWER && call.ownFile != null), searching, onBack = back,
                        onSearch = {
                            searching = true
                            scope.launch {
                                val found = withContext(Dispatchers.IO) { app.phoneRecordings.find(call, app.calls.calls.value) }
                                if (found != null) { app.calls.update(call.id) { it.copy(phoneFile = found) }; app.sender.kick() } else say("No recording found for this call")
                                searching = false
                            }
                        },
                        onCall = { dial(Plan(call.number, call.crm.leadId, call.crm.leadName, call.crm.test)) },
                        onDelete = { back(); app.calls.delete(call.id) },
                        onPhoneHeard = { h -> app.calls.update(call.id) { it.copy(phoneHeard = h) } },
                        onOwnHeard = { h -> app.calls.update(call.id) { it.copy(ownHeard = h) } },
                        onAnswer = { answer = call.id }, onSend = { app.sender.kick(); say("Sending…") }, onLead = { go("lead/$it") }, onRecording = { recording = it },
                    )
                    s == null || user == null -> LoginScreen(
                        app.prefs.server.ifEmpty { BuildConfig.CRM_URL }, app.prefs.email, message, app.api::login,
                        onDone = { address, email -> app.prefs.server = address; app.prefs.email = email; tab = Tab.HOME; pages = emptyList(); app.sender.kick() }, onCheck = { go("check") },
                    )
                    page?.startsWith("lead/") == true -> LeadScreen(
                        app.api, user, s.meta, page.substringAfter('/').toLong(), resumes to steps.values.count { it == Step.DONE }, back, ::dial, { go("lead/$it") }, ::open,
                    )
                    page == "ask" -> AskScreen(ask, back) { go("lead/$it") }
                    page == "reports" -> ReportsScreen(app.api, back)
                    tab == Tab.HOME -> HomeScreen(
                        user, s.meta, load(s.account, resumes to steps.values.count { it == Step.DONE }) { app.api.dashboard() }, ready, needs, unsent,
                        onCheck = { go("check") }, onCalls = { tab = Tab.CALLS },
                        onLeads = { v -> leads.q = ""; leads.stage = null; leads.campaign = null; leads.mine = false; leads.view = v; leads.changed(); tab = Tab.LEADS },
                        onLead = { go("lead/$it") }, onCall = ::dial,
                    )
                    tab == Tab.LEADS -> LeadsScreen(leads, user, s.meta, { go("lead/$it") }, ::dial)
                    tab == Tab.DIAL -> {
                        var found by remember { mutableStateOf<Lead?>(null) }
                        LaunchedEffect(number) { found = null; if (PhoneNumbers.digits(number).length >= 10) { delay(400); found = attempt { app.api.findLead(number) }.first } }
                        DialerScreen(
                            number, { if (PhoneNumbers.digits(it).length <= PhoneNumbers.MAX_DIGITS) number = it }, ready.words().first, ready.words().second,
                            found?.name, { found?.let { go("lead/${it.id}") } }, onRecorder = { go("check") },
                            onCall = { dial(Plan(number, found?.id, found?.name)) },
                        )
                    }
                    tab == Tab.CALLS -> CallsScreen(calls, ::step, sending, { go("call/$it") }, { tab = Tab.DIAL })
                    else -> MoreScreen(user, s.server, unsent + needs, BuildConfig.VERSION_NAME, s.meta.aiEnabled, { go("ask") }, { go("reports") }, { go("check") }, onLogout = {
                        scope.launch(Dispatchers.IO) { app.api.logout(); app.calls.forgetSent(s.account) }
                    })
                }
            }
        }

        if (recording != 0L && s != null) RecordingSheet(app.api, recording) { recording = 0 }
        val asking = calls.firstOrNull { it.id == answer }
        if (asking != null && s != null && user != null) when (step(asking)) {
            Step.ASK_RESULT -> ResultSheet(s.meta, asking.crm.leadName ?: PhoneNumbers.pretty(asking.number), asking.talkSec == 0, { answer = 0 }) { outcome, notes, at ->
                if (app.sender.chooseResult(asking.id, outcome, notes, at)) { answer = 0; null } else "This call was sent in the meantime."
            }
            Step.ASK_LEAD -> UnknownNumberSheet(app.api, asking.number, user.isManager, { answer = 0 }, { id, name -> app.sender.linkLead(asking.id, id, name) }, { app.sender.keepHere(asking.id); answer = 0 })
            else -> LaunchedEffect(step(asking)) { if (step(asking) != Step.WAIT) answer = 0 }
        }
        unrecorded?.let { p ->
            AlertDialog(
                onDismissRequest = { unrecorded = null },
                title = { Text("This call will not be recorded") },
                text = { Text("The app recorder is off, for example because the phone was restarted. Start it again in the phone check.") },
                confirmButton = { TextButton({ unrecorded = null; go("check") }) { Text("Open phone check") } },
                dismissButton = { TextButton({ unrecorded = null; dial(p, anyway = true) }) { Text("Call anyway") } },
            )
        }
    }

    // ---- calling ----

    /** Who to call. A test call never goes to the CRM. */
    data class Plan(val number: String, val leadId: Long? = null, val leadName: String? = null, val test: Boolean = false)

    private fun place(p: Plan, account: String?): Long? {
        val number = PhoneNumbers.clean(p.number)
        if (!PhoneNumbers.isCallable(number)) { say("Enter a valid number"); return null }
        val tel = Uri.fromParts("tel", number, null)
        // Emergency numbers belong to the phone's own dialer. They are never recorded here.
        val phone = getSystemService(TelephonyManager::class.java)
        if (runCatching { phone.isEmergencyNumber(number) }.getOrDefault(number in setOf("112", "100", "101", "102", "108"))) { open(Intent(Intent.ACTION_DIAL, tel)); return null }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            askPermissions(); return null
        }
        if (getSystemService(TelecomManager::class.java).isInCall) { say("A call is already in progress"); return null }
        val test = p.test || account == null
        val entry = app.calls.add(number, Delivery(account = if (test) null else account, leadId = p.leadId.takeIf { !test }, leadName = p.leadName.takeIf { !test }, keep = test, test = test))
        CallService.start(this, entry.id)
        return if (open(Intent(Intent.ACTION_CALL, tel))) entry.id else null
    }

    // ---- this phone ----

    private fun wanted(): List<Pair<String, String>> = buildList {
        add(Manifest.permission.CALL_PHONE to "Call")
        add(Manifest.permission.READ_PHONE_STATE to "Phone")
        add(Manifest.permission.READ_CALL_LOG to "Call log")
        add((if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE) to "Audio files")
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS to "Notification")
    }

    private fun missing() = wanted().filter { checkSelfPermission(it.first) != PackageManager.PERMISSION_GRANTED }

    private fun readFacts(folders: List<PhoneRecordings.Folder>): PhoneFacts {
        val dialer = getSystemService(TelecomManager::class.java).defaultDialerPackage.orEmpty()
        val name = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(dialer, 0)).toString() }.getOrDefault(dialer)
        return PhoneFacts(
            model = "${Build.MANUFACTURER.replaceFirstChar(Char::uppercase)} ${Build.MODEL}", android = "Android ${Build.VERSION.RELEASE}",
            dialerName = "$name ($dialer)", googleDialer = dialer == "com.google.android.dialer",
            missing = missing().map { it.second }, folders = folders,
        )
    }

    private fun openPhoneApp() {
        val dialer = getSystemService(TelecomManager::class.java).defaultDialerPackage
        open(dialer?.let(packageManager::getLaunchIntentForPackage) ?: Intent(Intent.ACTION_DIAL))
    }

    /** Opens Developer options and, on most phones, jumps to the Wireless debugging line. */
    private fun developerOptions() = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).putExtra(":settings:fragment_args_key", "toggle_adb_wireless")

    /** What the next agent needs to know about this phone. No names, no numbers: file names only as a pattern. */
    private fun share(f: PhoneFacts, calls: List<CallEntry>, phone: Result, recorder: RecorderState) {
        val text = buildList {
            add("Sales Dialer report ${BuildConfig.VERSION_NAME}")
            add("Phone: ${f.model}, ${f.android}")
            add("Phone app: ${f.dialerName}")
            if (f.missing.isNotEmpty()) add("Missing permissions: ${f.missing.joinToString()}")
            add("Connected test calls: ${calls.count { it.connected }}")
            add("")
            add("Phone's own recording: ${phone.words().first}")
            f.folders.take(3).forEach { add("  Folder: ${Report.folder(it.name)} (${it.count})") }
            calls.firstOrNull { it.connected && it.phoneFile != null }?.let { c ->
                add("  File: ${Report.pattern(c.phoneFile!!.name)}, ${c.phoneFile.durationMs / 1000} s for ${c.talkSec} s of talk")
            }
            add("")
            add("App recorder: ${recorder.words().first}" + if (recorder is RecorderState.Failed) " (${recorder.message})" else "")
            RecordMode.entries.forEach { m ->
                val same = calls.filter { (it.ownFile?.mode ?: it.ownMode) == m.label }
                val last = same.firstOrNull { it.connected && it.ownTried }
                val extra = last?.ownFile?.detail?.ifEmpty { null } ?: last?.ownError
                add("  ${m.label}: ${PhoneCheck.ownRecording(same.map { it.checked() }).words().first}" + (extra?.let { " ($it)" } ?: ""))
            }
        }.joinToString("\n")
        open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share report"))
    }

    private fun open(intent: Intent): Boolean = try { startActivity(intent); true } catch (e: ActivityNotFoundException) { say("This phone could not open it"); false } catch (e: SecurityException) { say("Permission denied"); false }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object { @Volatile var visible = false }
}
