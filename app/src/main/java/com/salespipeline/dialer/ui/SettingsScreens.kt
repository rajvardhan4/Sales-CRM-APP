package com.salespipeline.dialer.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.R
import com.salespipeline.dialer.core.*
import com.salespipeline.dialer.net.CrmApi
import org.json.JSONArray
import org.json.JSONObject

/** Copies a text. [secret]: Android shows no preview of it. */
private fun copy(context: Context, text: String, secret: Boolean = false) = context.getSystemService(ClipboardManager::class.java).setPrimaryClip(
    ClipData.newPlainText("Sales Pipeline", text).apply { if (secret) description.extras = PersistableBundle().apply { putBoolean(if (android.os.Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true) } },
)

@Composable
fun SettingsScreen(api: CrmApi, user: User, server: String, unsent: Int, version: String, theme: ThemeMode, onTheme: (ThemeMode) -> Unit, go: (String) -> Unit, onUpdate: () -> Unit, onLogout: () -> Unit, onChanged: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    var danger by remember { mutableStateOf(false) }
    @Composable fun Entry(title: String, icon: Int, color: Color, page: String, text: String? = null) = Row2(title, text, onClick = { go(page) }, start = { IconTile(icon, color) })
    Page("Settings") {
        Group { Row2(user.name, "${user.email}\n${user.roleLabel}", start = { Avatar(user.name, 54.dp) }) }
        Group("Appearance") { Box(Modifier.padding(12.dp)) { Segmented(ThemeMode.entries.map { it to it.label }, theme, onTheme) } }
        Group("Calling") {
            Entry("Calls on this phone", R.drawable.ic_history, Color(0xFF17A35B), "calls", if (unsent > 0) "$unsent not in the CRM yet" else null); Line()
            Entry("Phone check", R.drawable.ic_phone, Color(0xFF0FA3A0), "check", "Call recording on this phone")
        }
        if (!user.canSendRecordings) Banner("Recordings stay on this phone", "The CRM takes recordings only from managers and admins. Write the result after each call. To send recordings, ask your admin for the Manager role.", Tone.WARN)
        if (user.isManager) Group("Work") {
            Entry("Import leads", R.drawable.ic_upload, Color(0xFF17A35B), "import"); Line()
            Entry("Call recordings", R.drawable.ic_wave, Color(0xFFE64E7B), "recordings"); Line()
            Entry("Campaigns", R.drawable.ic_megaphone, Color(0xFFF0823C), "campaigns"); Line()
            Entry("Team", R.drawable.ic_people, Color(0xFF2B8CE6), "team")
        }
        Group("Account") {
            Entry("Claude connector", R.drawable.ic_ai, Color(0xFFD97757), "connector"); Line()
            Entry("Change password", R.drawable.ic_lock, Color(0xFF6E6D80), "password")
        }
        if (user.isAdmin) Group("Admin") {
            Entry("Hot, Warm, Cold", R.drawable.ic_flame, Color(0xFFE5495B), "scores"); Line()
            Entry("Call recording setup", R.drawable.ic_gear, Color(0xFF6A5CFF), "callsetup"); Line()
            Entry("Password reset email", R.drawable.ic_mail, Color(0xFF2B8CE6), "mail"); Line()
            Entry("Security log", R.drawable.ic_shield, Color(0xFF4B3BE0), "audit")
        }
        if (user.isAdmin) Group("Danger zone", foot = "Deletes all leads, campaigns and recordings. Logins and settings stay.") { Row2("Delete all data", onClick = { danger = true }, danger = true, start = { IconTile(R.drawable.ic_trash, Color(0xFFE5495B)) }) }
        Group("App") { Row2("Check for updates", "You have version $version", onClick = onUpdate, start = { IconTile(R.drawable.ic_download, Color(0xFF17A35B)) }) }
        SoftButton("Sign out", Modifier.fillMaxWidth(), danger = true) { sure = true }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Logo(44.dp); Text("Sales Pipeline", fontSize = 15.sp, fontWeight = FontWeight.SemiBold); Small("Version $version")
        }
    }
    if (sure) Confirm(
        "Sign out?", if (unsent > 0) "Calls not in the CRM yet: $unsent. They stay safe on this phone and continue when you sign in again." else "All calls of this phone are in the CRM.", "Sign out", { sure = false }, onLogout,
    )
    if (danger) DeleteAllSheet(api, { danger = false }) { danger = false; onChanged() }
}

@Composable
private fun DeleteAllSheet(api: CrmApi, onClose: () -> Unit, onDone: () -> Unit) {
    val page = load("counts") { api.get("/data/counts") }
    var word by remember { mutableStateOf("") }
    val act = rememberAct()
    Sheet("Delete all data", "This cannot be undone.", onClose) {
        Show(page) { c ->
            Banner("This will be gone for good", "${c.optInt("leads")} leads with their history, ${c.optInt("campaigns")} campaigns and ${c.optInt("recordings")} call recordings. Export your leads first if you may need them.", Tone.BAD)
            Field("Type DELETE to go on", word) { word = it.take(10) }
            SoftButton(if (act.busy) "Deleting…" else "Delete everything", Modifier.fillMaxWidth(), enabled = word == "DELETE" && !act.busy, danger = true) { act.run("All data deleted", { api.write("POST", "/data/delete-all", "confirm" to "DELETE") }) { onDone() } }
        }
    }
}

@Composable
fun PasswordScreen(api: CrmApi, onBack: () -> Unit) {
    var now by remember { mutableStateOf("") } // passwords live only on this page, never in storage
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val act = rememberAct()
    Page("Change password", onBack) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Current password", now, secret = true) { now = it.take(200) }
            Field("New password", new, secret = true) { new = it.take(200) }
            Field("New password again", again, secret = true) { again = it.take(200) }
        }
        Small("10 or more characters with letters and numbers. Other devices are signed out.")
        if (again.isNotEmpty() && again != new) Banner("Not the same yet", "The two new passwords are different.", Tone.WARN)
        MainButton("Change password", enabled = now.isNotEmpty() && new.length >= 10 && new == again && !act.busy) { act.run("Password changed", { api.write("POST", "/auth/password", "current" to now, "next" to new) }) { now = ""; new = ""; again = ""; onBack() } }
    }
}

@Composable
fun ConnectorScreen(api: CrmApi, meta: Meta, server: String, onBack: () -> Unit) {
    val page = load("tokens") { api.items("/tokens") }
    val context = LocalContext.current
    val act = rememberAct()
    var name by remember { mutableStateOf("") }
    var fresh by remember { mutableStateOf<String?>(null) }
    var gone by remember { mutableStateOf<JSONObject?>(null) }
    Page("Claude connector", onBack) {
        Small("Lets Claude work with your leads: find, update and report. It can do what your own login can do.")
        Small("Claude is set up on a computer, under Settings, Connectors. Tokens are only for tools that cannot sign in.")
        Group("Access tokens", foot = "Only for tools that cannot sign in. Anyone with a token can use the CRM as you.") {
            Show(page) { rows ->
                if (rows.isEmpty()) Empty("No tokens.")
                rows.forEachIndexed { i, t -> if (i > 0) Line(); Row2(t.text("name") ?: "", "${t.text("token_prefix") ?: ""}… · ${t.time("last_used_at")?.let { "used ${Times.show(it)}" } ?: "never used"}") { TextButton({ gone = t }) { Text("Revoke", color = MaterialTheme.colorScheme.error) } } }
            }
        }
        Field("Name of a new token", name, hint = "For example: Claude Desktop") { name = it.take(80) }
        MainButton("Create token", enabled = name.trim().length >= 2 && !act.busy) { act.run(null, { api.write("POST", "/tokens", "name" to name.trim()) }) { fresh = it.text("token"); name = ""; page.reload() } }
    }
    fresh?.let { t ->
        Sheet("Your new token", "It is shown only now. Copy it to a safe place.", { fresh = null }) {
            Group { Text(t, Modifier.padding(16.dp), fontSize = 15.sp, lineHeight = 21.sp) }
            MainButton("Copy", icon = R.drawable.ic_copy) { copy(context, t, secret = true); act.say("Copied"); fresh = null }
        }
    }
    gone?.let { t -> Confirm("Revoke ${t.text("name")}?", "Tools that use this token stop working at once.", "Revoke", { gone = null }) { act.run("Token revoked", { api.write("DELETE", "/tokens/${t.getLong("id")}") }) { page.reload() } } }
}

@Composable
fun ScoresScreen(api: CrmApi, onBack: () -> Unit, onChanged: () -> Unit) {
    val page = load("scores") { api.get("/score-levels") }
    val act = rememberAct()
    Page("Hot, Warm, Cold", onBack) {
        Show(page) { d ->
            var hot by remember(d) { mutableIntStateOf(d.optInt("hot")) }
            var warm by remember(d) { mutableIntStateOf(d.optInt("warm")) }
            val scores = remember(d) { d.optJSONArray("scores")?.let { a -> List(a.length()) { i -> a.getJSONArray(i).let { it.getInt(0) to it.getInt(1) } } }.orEmpty() }
            fun count(r: IntRange) = scores.filter { it.first in r }.sumOf { it.second }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple("Hot", hot..100, Tone.BAD), Triple("Warm", warm until hot, Tone.WARN), Triple("Cold", 0 until warm, Tone.PLAIN)).forEach { (t, r, tone) ->
                    Box(Modifier.weight(1f)) { Group { Column(Modifier.fillMaxWidth().padding(8.dp, 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) { Text("${count(r)}", fontSize = 24.sp, fontWeight = FontWeight.Bold); Badge2(t, tone); Small("${r.first} to ${r.last}") } } }
                }
            }
            Group(foot = "Counts are your leads right now. A score never changes here, only its Hot, Warm or Cold label, for the whole team.") {
                Level("Hot starts at", hot, 2..100) { hot = it; if (warm >= hot) warm = hot - 1 }
                Line(); Level("Warm starts at", warm, 1..99) { warm = it; if (hot <= warm) hot = warm + 1 }
            }
            MainButton("Save", enabled = (hot != d.optInt("hot") || warm != d.optInt("warm")) && !act.busy) { act.run("Saved", { api.write("PUT", "/score-levels", "hot" to hot, "warm" to warm) }) { page.reload(); onChanged() } }
            d.optJSONObject("defaults")?.let { s -> if (hot != s.optInt("hot") || warm != s.optInt("warm")) TextButton({ hot = s.optInt("hot"); warm = s.optInt("warm") }, Modifier.fillMaxWidth()) { Text("Use ${s.optInt("hot")} and ${s.optInt("warm")} (standard)") } }
        }
    }
}

@Composable
private fun Level(title: String, value: Int, range: IntRange, onChange: (Int) -> Unit) = Column(Modifier.padding(16.dp, 12.dp)) {
    Row { Text(title, Modifier.weight(1f), fontSize = 16.sp); Text("$value", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
    Slider(value.toFloat(), { onChange(it.toInt().coerceIn(range)) }, valueRange = range.first.toFloat()..range.last.toFloat(), colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant))
}

@Composable
fun MailScreen(api: CrmApi, onBack: () -> Unit) {
    val page = load("mail") { api.get("/mail") }
    val act = rememberAct()
    var off by remember { mutableStateOf(false) }
    Page("Password reset email", onBack) {
        Show(page) { m ->
            var provider by remember(m) { mutableStateOf(m.text("provider") ?: "gmail") }
            var from by remember(m) { mutableStateOf(m.text("user") ?: "") }
            var to by remember(m) { mutableStateOf(m.text("to") ?: "") }
            var password by remember(m) { mutableStateOf("") }
            val on = m.optBoolean("connected")
            Banner(if (on) "Connected" else if (m.optBoolean("needs_password")) "Password needed again" else "Not connected", m.text("last_error") ?: if (on) "A reset link can be sent when someone forgets the password." else "Connect a mailbox to use \"Forgot password?\".", if (m.text("last_error") != null) Tone.BAD else if (on) Tone.GOOD else Tone.WARN)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Group { SelectRow("Mailbox", listOf("gmail" to "Gmail", "hostinger" to "Hostinger Email"), provider) { provider = it } }
                Field("Send from", from, type = KeyboardType.Email) { from = it.take(190) }
                Field(if (provider == "gmail") "App Password of this mailbox" else "Password of this mailbox", password, hint = if (on) "Saved. Type only to change it" else null, secret = true) { password = it.take(200) }
                Field("Send reset links to", to, type = KeyboardType.Email) { to = it.take(190) }
            }
            if (provider == "gmail") Small("Gmail needs a 16-letter App Password (Google account, Security, 2-step verification, App passwords), not your normal password.")
            MainButton(if (act.busy) "Checking…" else "Save and check", enabled = from.contains('@') && to.contains('@') && (on || password.isNotEmpty()) && !act.busy) {
                act.run("Saved", { api.write("PUT", "/mail", *listOfNotNull("provider" to provider, "user" to from.trim(), "to" to to.trim(), if (password.isEmpty()) null else "password" to password).toTypedArray()) }) { password = ""; page.reload() }
            }
            if (on || m.optBoolean("needs_password")) SoftButton("Disconnect", Modifier.fillMaxWidth(), danger = true) { off = true }
        }
    }
    if (off) Confirm("Disconnect the mailbox?", "\"Forgot password?\" stops working until you connect one again.", "Disconnect", { off = false }) { act.run("Disconnected", { api.write("DELETE", "/mail") }) { page.reload() } }
}

@Composable
fun AuditScreen(api: CrmApi, onBack: () -> Unit) {
    val page = load("audit") { api.items("/audit").map { Triple((it.text("action") ?: "").replace('_', ' ').replaceFirstChar(Char::uppercase), it, it.time("created_at")) } }
    val keep = load("auditkeep") { api.get("/audit/settings") }
    val act = rememberAct()
    Page("Security log", onBack) {
        // Shown only when the CRM offers it (older CRM versions do not).
        keep.data?.let { k ->
            val choices = k.optJSONArray("choices")?.let { a -> List(a.length()) { a.getInt(it) } }.orEmpty()
            Group("Keep entries", foot = "Older entries are deleted by themselves, once an hour. Shortest time is 30 days, so nobody can hide what they just did.") {
                SelectRow("Keep for", choices.map { it to if (it == 0) "Always" else if (it == 365) "1 year" else "$it days" }, k.optInt("keep_days")) { d ->
                    act.run(null, { api.write("PUT", "/audit/settings", "keep_days" to d) }) { r -> act.say(if (r.optInt("removed") > 0) "Saved. ${r.optInt("removed")} old entries deleted." else "Saved"); keep.reload(); page.reload() }
                }
            }
        }
        Show(page) { rows ->
            Group(foot = "The last 200 entries.") {
                if (rows.isEmpty()) Empty("Nothing yet.")
                rows.forEachIndexed { i, (title, o, at) -> if (i > 0) Line(); Row2(title, listOfNotNull(o.text("user_name") ?: "Nobody signed in", at?.let { Times.show(it) }, o.text("entity")?.let { e -> "$e ${o.text("entity_id") ?: ""}".trim().replace('_', ' ') }, o.text("ip")).joinToString(" · ")) }
            }
        }
    }
}

private val TRANSCRIBE = listOf("auto" to "Auto", "online" to "Online AI", "worker" to "Own computer")
private val ENGINES = listOf("auto" to "Auto", "online" to "Online AI", "local" to "Own computer", "claude" to "Claude")
private val LANGUAGES = listOf("" to "Find out by itself", "hi" to "Hindi", "en" to "English")
private val KEEP = listOf(0 to "Always", 7 to "7 days", 30 to "30 days", 90 to "90 days", 180 to "180 days", 365 to "1 year")

@Composable
fun CallSetupScreen(api: CrmApi, onBack: () -> Unit) {
    val page = load("callsetup") { api.get("/calls/settings") }
    val act = rememberAct()
    val context = LocalContext.current
    var key by remember { mutableStateOf("") }
    var off by remember { mutableStateOf(false) }
    var rotate by remember { mutableStateOf(false) }
    var fresh by remember { mutableStateOf<String?>(null) }
    Page("Call recording setup", onBack) {
        Show(page) { s ->
            val numbers = remember(s) { mutableStateListOf<Pair<String, String>>().apply { addAll(s.list("numbers") { (it.text("number") ?: "") to (it.text("label") ?: "") }) } }
            var keep by remember(s) { mutableIntStateOf(s.optInt("keep_audio_days")) }
            var only by remember(s) { mutableStateOf(s.optBoolean("auto_only_leads")) }
            var engine by remember(s) { mutableStateOf(s.text("ai_engine") ?: "auto") }
            var by by remember(s) { mutableStateOf(s.text("transcribe_by") ?: "auto") }
            var language by remember(s) { mutableStateOf(s.text("stt_language") ?: "") }
            val online = s.optJSONObject("online") ?: JSONObject()
            val queue = s.optJSONObject("queue") ?: JSONObject()

            Group("Status") {
                Row2("Waiting for a transcript") { Text("${queue.optInt("pending") + queue.optInt("transcribing")}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                Line(); Row2("Waiting for the AI review") { Text("${queue.optInt("transcribed") + queue.optInt("analyzing")}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                Line(); Row2("Failed") { Text("${queue.optInt("failed")}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            }

            val problem = online.optJSONObject("status")?.takeIf { it.has("ok") && !it.optBoolean("ok") }?.text("error")
            Group("Online AI key", foot = "Makes transcripts and reviews. Free key from console.groq.com. The key is kept encrypted on the CRM, never on this phone.") {
                Row2(if (online.optBoolean("key_set")) "Connected" else if (online.optBoolean("unreadable")) "Enter the key again" else "Not connected", problem ?: if (online.optBoolean("from_env")) "Set on the server" else online.text("hint")?.let { "Key ends with $it" }) {
                    if (online.optBoolean("key_set") && !online.optBoolean("from_env")) TextButton({ off = true }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                    Badge2(if (problem != null) "Problem" else if (online.optBoolean("key_set")) "On" else "Off", if (problem != null) Tone.BAD else if (online.optBoolean("key_set")) Tone.GOOD else Tone.PLAIN)
                }
                if (!online.optBoolean("from_env")) Column(Modifier.padding(16.dp, 4.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(if (online.optBoolean("key_set")) "New key" else "Key", key, secret = true) { key = it.trim().take(200) }
                    SoftButton(if (act.busy) "Checking…" else "Save key", Modifier.fillMaxWidth(), enabled = key.length >= 20 && !act.busy) { act.run("Key saved", { api.write("PUT", "/calls/online-key", "key" to key) }) { key = ""; page.reload() } }
                }
            }

            Group("Transcript and AI", foot = "Auto uses the online AI once its key is set.") {
                SelectRow("Transcript by", TRANSCRIBE, by) { by = it }
                Line(); SelectRow("AI review by", ENGINES, engine) { engine = it }
                Line(); SelectRow("Language of the calls", LANGUAGES, language) { language = it }
            }
            Group("Recordings", foot = "Transcripts and results stay when the audio is deleted.") {
                SelectRow("Keep the audio", if (KEEP.any { it.first == keep }) KEEP else KEEP + (keep to "$keep days"), keep) { keep = it }
                Line(); SwitchRow("Only numbers of leads", only, "For files that come in automatically") { only = it }
            }
            Group("Your calling numbers", foot = "The CRM never takes these for the customer's number. At most 5.") {
                if (numbers.isEmpty()) Empty("No numbers yet.")
                numbers.forEachIndexed { i, (n, l) ->
                    Row(Modifier.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field("Number", n, Modifier.weight(1.2f), type = KeyboardType.Phone) { numbers[i] = it.take(30) to l }
                        Field("Name", l, Modifier.weight(1f)) { numbers[i] = n to it.take(40) }
                        IconButton({ numbers.removeAt(i) }) { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_close), "Remove this number") }
                    }
                }
                if (numbers.size < 5) TextButton({ numbers += "" to "" }, Modifier.padding(horizontal = 8.dp)) { Text("Add a number") }
            }
            MainButton(if (act.busy) "Saving…" else "Save", enabled = !act.busy && numbers.all { it.first.isBlank() || it.first.trim().length >= 6 }) {
                val list = JSONArray(numbers.filter { it.first.isNotBlank() }.map { JSONObject().put("number", it.first.trim()).put("label", it.second.trim()) })
                act.run("Saved", { api.write("PUT", "/calls/settings", "numbers" to list, "keep_audio_days" to keep, "auto_only_leads" to only, "ai_engine" to engine, "transcribe_by" to by, "stt_language" to language) }) { page.reload() }
            }

            Group("Own computer (optional)", foot = "A PC of yours can make the transcripts instead of the online AI.") {
                Row2("Last seen", s.text("worker_info")) { Small(s.time("worker_last_seen")?.let { Times.show(it) } ?: "Never") }
                Line(); Row2("Worker key", s.optJSONObject("worker_key")?.text("prefix")?.let { "$it…" } ?: "None yet") { TextButton({ rotate = true }) { Text("New key") } }
            }
        }
    }
    if (off) Confirm("Remove the key?", "Transcripts and AI reviews stop until a key is set again.", "Remove", { off = false }) { act.run("Key removed", { api.write("DELETE", "/calls/online-key") }) { page.reload() } }
    if (rotate) Confirm("Create a new worker key?", "The old key stops working at once.", "Create", { rotate = false }) { act.run(null, { api.write("POST", "/calls/worker-key") }) { fresh = it.text("key"); page.reload() } }
    fresh?.let { t ->
        Sheet("New worker key", "It is shown only now. Put it on the computer that makes the transcripts.", { fresh = null }) {
            Group { Text(t, Modifier.padding(16.dp), fontSize = 15.sp, lineHeight = 21.sp) }
            MainButton("Copy", icon = R.drawable.ic_copy) { copy(context, t, secret = true); act.say("Copied"); fresh = null }
        }
    }
}
