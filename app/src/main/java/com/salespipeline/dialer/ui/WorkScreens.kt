package com.salespipeline.dialer.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.R
import com.salespipeline.dialer.core.*
import com.salespipeline.dialer.net.ApiError
import com.salespipeline.dialer.net.CrmApi
import com.salespipeline.dialer.net.ServerError
import kotlinx.coroutines.delay
import java.io.File
import java.util.UUID

/** A file the user picked: name, size and when it was last changed. */
private class Picked(val uri: Uri, val name: String, val size: Long, val changed: Long)

private fun look(context: Context, uri: Uri): Picked {
    var name = "file"; var size = -1L; var changed = 0L
    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
            c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { size = c.getLong(it) }
            c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED).takeIf { it >= 0 && !c.isNull(it) }?.let { changed = c.getLong(it) }
        }
    }
    return Picked(uri, name, size, if (changed > 0) changed else System.currentTimeMillis())
}

// ---- recordings ----

private val RECORDING_FILTERS = listOf("all" to "All", "hot" to "Hot", "unmatched" to "No lead", "pending" to "Working", "failed" to "Failed")

@Composable
fun RecordingsScreen(api: CrmApi, refresh: Any?, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    var filter by remember { mutableStateOf("all") }
    var limit by remember(filter) { mutableIntStateOf(50) }
    var add by remember { mutableStateOf(false) }
    val page = load("recordings/$filter", refresh to limit) { api.recordings(filter, limit = limit) }
    // The CRM is still working on some of them: look again now and then.
    LaunchedEffect(page.data) { if (page.data?.first?.any { it.working } == true) { delay(10_000); page.reload() } }
    Page("Call recordings", onBack, right = { TopIcon(R.drawable.ic_upload, "Add recordings") { add = true } }) {
        Chips { RECORDING_FILTERS.forEach { (k, t) -> Pick(t, filter == k) { filter = k } } }
        Show(page) { (rows, total) ->
            Group(foot = if (rows.isNotEmpty()) "$total recordings" else null) {
                if (rows.isEmpty()) Empty("No recordings here. Calls made with this app come in by themselves.")
                rows.forEachIndexed { i, r ->
                    if (i > 0) Line()
                    val who = r.leadName ?: r.phone?.let(PhoneNumbers::pretty) ?: "Unknown number"
                    Row2(
                        who, listOfNotNull(r.calledAt?.let { Times.show(it) }, r.seconds?.let { clock(it * 1000L) }, r.by, if (r.leadId == null) "No lead" else null, if (r.isTest) "Test" else null).joinToString(" · "),
                        onClick = { onOpen(r.id) }, start = { Avatar(who, 38.dp) },
                    ) { recordingWords(r.status, r.verdict).let { (t, tone) -> Badge2(t, tone) } }
                }
            }
            if (rows.size < total && limit < 100) SoftButton("Show more", Modifier.fillMaxWidth()) { limit = 100 }
        }
    }
    if (add) UploadSheet(api, { add = false }) { add = false; page.reload() }
}

@Composable
private fun UploadSheet(api: CrmApi, onClose: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val act = rememberAct()
    var files by remember { mutableStateOf<List<Picked>>(emptyList()) }
    var phone by remember { mutableStateOf("") }
    var step by remember { mutableIntStateOf(0) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { u -> files = u.take(20).map { look(context, it) } }
    Sheet("Add recordings", "For calls that were not made with this app", { if (!act.busy) onClose() }) {
        SoftButton(if (files.isEmpty()) "Choose audio files" else "${files.size} chosen", Modifier.fillMaxWidth(), enabled = !act.busy) { pick.launch(arrayOf("audio/*", "video/3gpp", "application/octet-stream")) }
        if (files.isNotEmpty()) Small(files.joinToString("\n") { it.name })
        Field("Number of the customer", phone, hint = "Only when it is not in the file name", type = KeyboardType.Phone) { phone = it.take(30) }
        Small("Up to 20 files, 60 MB each. The CRM finds the lead by the number.")
        MainButton(if (act.busy) "Sending $step of ${files.size}…" else "Send", enabled = files.isNotEmpty() && !act.busy) {
            act.run(null, {
                var doubles = 0
                files.forEachIndexed { i, f ->
                    step = i + 1
                    if (f.size > 60L * 1024 * 1024) throw ServerError(0, "${f.name} is larger than 60 MB.")
                    val copy = File(context.cacheDir, "up-${UUID.randomUUID()}")
                    try {
                        context.contentResolver.openInputStream(f.uri)?.use { from -> copy.outputStream().use { from.copyTo(it) } } ?: throw ServerError(0, "${f.name} could not be opened.")
                        if (api.sendRecording(copy, f.name, phone.trim(), f.changed).duplicate) doubles++
                    } finally { copy.delete() }
                }
                doubles
            }) { d -> act.say(if (d == 0) "Sent. The transcript follows soon." else "Sent. $d were already in the CRM."); onDone() }
        }
    }
}

@Composable
fun RecordingScreen(api: CrmApi, user: User, id: Long, onBack: () -> Unit, onLead: (Long) -> Unit) {
    val page = load("rec/$id") { api.recording(id) }
    val act = rememberAct()
    var link by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    LaunchedEffect(page.data) { if (page.data?.working == true) { delay(8_000); page.reload() } }
    Page("Recorded call", onBack, right = { if (user.isAdmin && page.data != null) TopIcon(R.drawable.ic_trash, "Delete recording") { delete = true } }) {
        Show(page) { r ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(r.leadName ?: r.phone?.let(PhoneNumbers::pretty) ?: "Unknown number", fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                Small(listOfNotNull(r.calledAt?.let { Times.show(it) }, r.seconds?.let { clock(it * 1000L) }, r.by).joinToString(" · "))
                recordingWords(r.status, r.verdict).let { (t, tone) -> Badge2(t, tone) }
            }
            if (r.audioGone) Banner("Audio deleted", "The CRM keeps the transcript and removes old audio by itself.", Tone.PLAIN) else Group { Audio(api, id, (r.seconds ?: 0) * 1000L) }
            if (r.error != null && r.status != "done") Banner("Please note", r.error, Tone.WARN)
            if (r.summary != null) Group("AI review") {
                Fact("Summary", roman(r.summary))
                r.interest?.let { Line(); Fact("Interest", "$it of 100") }
                if (r.points.isNotEmpty()) { Line(); Fact("What the customer said", r.points.joinToString("\n") { "• ${roman(it)}" }) }
                if (r.objections.isNotEmpty()) { Line(); Fact("Doubts", r.objections.joinToString("\n") { "• ${roman(it)}" }) }
                if (r.nextStep != null) { Line(); Fact("Next step", roman(r.nextStep)) }
            }
            Group("Lead") {
                if (r.leadId != null) Row2(r.leadName ?: "Open lead", r.phone?.let(PhoneNumbers::pretty), onClick = { onLead(r.leadId) }, start = { Avatar(r.leadName ?: "?", 38.dp) })
                else Row2("No lead with this number", r.phone?.let(PhoneNumbers::pretty))
                if (!r.logged) { Line(); Row2(if (r.leadId == null) "Choose the lead" else "Change the lead", onClick = { link = true }) }
            }
            if (r.transcript != null) Group("Transcript", foot = "In English letters (Hinglish).") {
                Text(roman(r.transcript).ifBlank { "No words were recognised." }, Modifier.padding(16.dp), fontSize = 15.sp, lineHeight = 23.sp)
            }
            if (!r.working) SoftButton(if (r.status == "failed") "Try again" else "Run the AI review again", Modifier.fillMaxWidth(), enabled = !act.busy) { act.run("Started", { api.retryRecording(id) }) { page.reload() } }
        }
    }
    if (link) LeadSheet(api, { link = false }) { l -> link = false; act.run("Linked to ${l.name}", { api.assignRecording(id, l.id) }) { page.reload() } }
    if (delete) Confirm("Delete this recording?", "Audio and transcript are deleted from the CRM. This cannot be undone.", "Delete", { delete = false }) { act.run("Recording deleted", { api.write("DELETE", "/calls/recordings/$id") }) { onBack() } }
}

/** One recording on the lead page: when, how long, what the AI made of it, and play. */
@Composable
fun RecordingCard(api: CrmApi, r: Recording, onOpen: () -> Unit) = Column(Modifier.fillMaxWidth()) {
    Row2(r.calledAt?.let { Times.show(it) } ?: "Recorded call", listOfNotNull(r.seconds?.let { clock(it * 1000L) }, r.by).joinToString(" · "), onClick = onOpen, start = { IconTile(R.drawable.ic_wave, Color(0xFFE64E7B)) }) {
        recordingWords(r.status, r.verdict).let { (t, tone) -> Badge2(t, tone) }
    }
    r.summary?.let { Text(roman(it), Modifier.padding(start = 58.dp, end = 16.dp, bottom = 4.dp), fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    if (!r.audioGone) Audio(api, r.id, (r.seconds ?: 0) * 1000L, small = true)
    Spacer(Modifier.height(6.dp))
}

/** Loads the audio when the user wants to hear it. The copy on the phone is deleted when the page closes. */
@Composable
private fun Audio(api: CrmApi, id: Long, ms: Long, small: Boolean = false) {
    val context = LocalContext.current
    val act = rememberAct()
    val file = remember(id) { File(context.cacheDir, "listen-$id") }
    var ready by remember(id) { mutableStateOf(false) }
    DisposableEffect(id) { onDispose { file.delete() } }
    if (ready) { Player(Uri.fromFile(file).toString(), ms); Spacer(Modifier.height(8.dp)) }
    else if (small) TextButton({ act.run(null, { api.audio(id, file) }) { ready = true } }, Modifier.padding(start = 46.dp), enabled = !act.busy) {
        Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_play), null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (act.busy) "Loading…" else "Listen")
    }
    else Row2(if (act.busy) "Loading the audio…" else "Listen to the call", "Audio is on the CRM", onClick = if (act.busy) null else ({ act.run(null, { api.audio(id, file) }) { ready = true } }), start = { IconTile(R.drawable.ic_wave, Color(0xFF6A5CFF)) })
}

// ---- import ----

@Composable
fun ImportScreen(api: CrmApi, meta: Meta, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val act = rememberAct()
    var file by remember { mutableStateOf<Picked?>(null) }
    var camp by remember { mutableStateOf<Long?>(meta.campaigns.firstOrNull()?.first) }
    var fresh by remember { mutableStateOf("") }
    var check by remember { mutableStateOf<org.json.JSONObject?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { file = look(context, u); check = null } }
    fun send(dry: Boolean) {
        val f = file ?: return
        act.run(null, {
            if (f.size > 8L * 1024 * 1024) throw ServerError(0, "The file is larger than 8 MB.")
            val data = context.contentResolver.openInputStream(f.uri)?.use { it.readBytes() } ?: throw ServerError(0, "The file could not be opened.")
            api.upload("/import", "file", listOf(f.name to data), "dry_run" to if (dry) "1" else "0", if (camp != null) "campaign_id" to "$camp" else "new_campaign" to fresh.trim())
        }) { r ->
            if (dry) check = r else { act.say("${r.optJSONObject("summary")?.optInt("inserted")} leads imported"); onDone() }
        }
    }
    Page("Import leads", onBack) {
        Small("Excel (.xlsx) or CSV, up to 8 MB, with a header row and a phone or email column. Meta lead files work as they are.")
        Group("1. File") { Row2(file?.name ?: "Choose a file", file?.size?.takeIf { it > 0 }?.let { "${it / 1024} KB" }, onClick = { pick.launch(arrayOf("*/*")) }, start = { IconTile(R.drawable.ic_upload, Color(0xFF17A35B)) }) }
        Group("2. Campaign") { SelectRow("Campaign", listOf<Pair<Long?, String>>(null to "New campaign…") + meta.campaigns, camp) { camp = it; check = null } }
        if (camp == null) Field("Name of the new campaign", fresh) { fresh = it.take(160); check = null }
        val ready = file != null && (camp != null || fresh.trim().length >= 2) && !act.busy
        check?.let { c ->
            val s = c.optJSONObject("summary") ?: org.json.JSONObject()
            Group("3. Check", foot = if (c.optInt("skippedEmptyRows") > 0) "${c.optInt("skippedEmptyRows")} empty rows are left out." else null) {
                listOf("Rows with a lead" to "total", "New leads" to "inserted", "Already in the CRM" to "skippedExisting", "Double in this file or CRM" to "duplicates", "Hot" to "hot", "Junk" to "junk").forEachIndexed { i, (t, k) ->
                    if (i > 0) Line(); Row2(t) { Text("${s.optInt(k)}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            val columns = c.list("columns") { (it.text("name") ?: "") to (it.text("kind") ?: "") }
            if (columns.isNotEmpty()) Group("Columns") { columns.forEachIndexed { i, (n, k) -> if (i > 0) Line(); Row2(n) { Badge2(k.replace('_', ' '), Tone.PLAIN) } } }
            MainButton(if (act.busy) "Importing…" else "Import ${s.optInt("inserted")} leads", enabled = ready && s.optInt("inserted") > 0) { send(false) }
        } ?: MainButton(if (act.busy) "Checking…" else "Check the file", enabled = ready) { send(true) }
    }
}

// ---- campaigns ----

private val SOURCES = listOf("meta" to "Meta Ads", "google" to "Google Ads", "website" to "Website", "referral" to "Referral", "manual" to "Manual", "other" to "Other")

private class Campaign(val id: Long, val name: String, val source: String, val text: String, val active: Boolean, val leads: Int, val won: Int, val contacted: Int)

@Composable
fun CampaignsScreen(api: CrmApi, user: User, onBack: () -> Unit, onLeads: (Long) -> Unit, onChanged: () -> Unit) {
    val page = load("campaigns") {
        api.items("/campaigns").map { Campaign(it.getLong("id"), it.text("name") ?: "", it.text("source") ?: "other", it.text("description") ?: "", it.optInt("is_active", 1) == 1 || it.optBoolean("is_active"), it.optInt("leads"), it.optInt("won"), it.optInt("contacted")) }
    }
    var edit by remember { mutableStateOf<Campaign?>(null) }
    var add by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<Campaign?>(null) }
    val act = rememberAct()
    Page("Campaigns", onBack, right = { if (user.isManager) TopIcon(R.drawable.ic_plus, "New campaign") { add = true } }) {
        Show(page) { rows ->
            if (rows.isEmpty()) Group { Empty("No campaigns yet.") }
            rows.forEach { c ->
                Group {
                    Row2(c.name, "${SOURCES.firstOrNull { it.first == c.source }?.second ?: c.source}${if (c.active) "" else " · closed"}", onClick = { onLeads(c.id) }, start = { IconTile(R.drawable.ic_megaphone, if (c.active) colorFor(c.name) else MaterialTheme.colorScheme.outline, 38.dp) })
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        listOf("Leads" to c.leads, "Contacted" to c.contacted, "Won" to c.won).forEach { (t, n) -> Column(Modifier.weight(1f)) { Text("$n", fontSize = 18.sp, fontWeight = FontWeight.SemiBold); Small(t) } }
                        if (user.isManager) TextButton({ edit = c }) { Text("Edit") }
                    }
                    Column(Modifier.padding(16.dp, 6.dp, 16.dp, 14.dp)) { Meter(if (c.leads == 0) 0f else c.contacted.toFloat() / c.leads) }
                }
            }
        }
    }
    if (add || edit != null) key(edit?.id) {
        val c = edit
        var name by remember { mutableStateOf(c?.name ?: "") }
        var source by remember { mutableStateOf(c?.source ?: "meta") }
        var text by remember { mutableStateOf(c?.text ?: "") }
        var active by remember { mutableStateOf(c?.active ?: true) }
        val close = { add = false; edit = null }
        Sheet(if (c == null) "New campaign" else "Edit campaign", null, close) {
            Field("Name", name) { name = it.take(160) }
            Group { SelectRow("Source", SOURCES, source) { source = it }; if (c != null) { Line(); SwitchRow("Active", active) { active = it } } }
            Field("Notes", text, lines = 2) { text = it.take(2000) }
            MainButton("Save", enabled = name.trim().length >= 2 && !act.busy) {
                act.run("Saved", {
                    if (c == null) api.write("POST", "/campaigns", "name" to name.trim(), "source" to source, "description" to text.trim().ifEmpty { null })
                    else api.write("PATCH", "/campaigns/${c.id}", "name" to name.trim(), "source" to source, "description" to text.trim().ifEmpty { null }, "is_active" to active)
                }) { close(); page.reload(); onChanged() }
            }
            if (c != null && user.isAdmin) SoftButton("Delete campaign", Modifier.fillMaxWidth(), danger = true) { delete = c; edit = null }
        }
    }
    delete?.let { c ->
        Confirm("Delete ${c.name}?", "Its ${c.leads} leads are deleted too, with their history and call recordings. This cannot be undone.", "Delete all", { delete = null }) {
            act.run("Campaign deleted", { api.write("DELETE", "/campaigns/${c.id}") }) { page.reload(); onChanged() }
        }
    }
}

// ---- team ----

private val ROLES = listOf("caller" to "Caller", "manager" to "Manager", "admin" to "Admin")

private class Member(val id: Long, val name: String, val email: String, val role: String, val active: Boolean, val seen: Long?)

@Composable
fun TeamScreen(api: CrmApi, user: User, meta: Meta, onBack: () -> Unit, onChanged: () -> Unit) {
    val page = load("team") { api.items("/users").map { Member(it.getLong("id"), it.text("name") ?: "", it.text("email") ?: "", it.text("role") ?: "caller", it.optInt("is_active", 1) == 1 || it.optBoolean("is_active"), it.time("last_login_at")) } }
    var edit by remember { mutableStateOf<Member?>(null) }
    var add by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<Member?>(null) }
    val act = rememberAct()
    Page("Team", onBack, right = { if (user.isAdmin) TopIcon(R.drawable.ic_plus, "Add a team member") { add = true } }) {
        Show(page) { rows ->
            Group(foot = "To send recordings from this app, a telecaller needs the Manager role.") {
                rows.forEachIndexed { i, m ->
                    if (i > 0) Line()
                    Row2(m.name, "${m.email}\n${if (!m.active) "Switched off" else m.seen?.let { "Last sign-in ${Times.show(it)}" } ?: "Never signed in"}", onClick = if (user.isAdmin) ({ edit = m }) else null, start = { Avatar(m.name) }) {
                        Badge2(ROLES.firstOrNull { it.first == m.role }?.second ?: m.role, if (!m.active) Tone.PLAIN else if (m.role == "admin") Tone.INFO else Tone.GOOD)
                    }
                }
            }
            Group("Give out leads", foot = "Open leads without an owner are shared equally, best scores first.") { Row2("Share unassigned leads", onClick = { share = true }, start = { IconTile(R.drawable.ic_swap, Color(0xFFF0823C)) }) }
        }
    }
    if (share) {
        val people = page.data.orEmpty().filter { it.active }
        val chosen = remember { mutableStateListOf<Long>().apply { addAll(people.filter { it.role != "admin" }.map { it.id }) } }
        var camp by remember { mutableStateOf<Long?>(null) }
        Sheet("Share unassigned leads", "Who should get them?", { share = false }) {
            Group { people.forEachIndexed { i, m -> if (i > 0) Line(); SwitchRow(m.name, m.id in chosen) { if (it) chosen += m.id else chosen -= m.id } } }
            Group { SelectRow("Campaign", listOf<Pair<Long?, String>>(null to "All campaigns") + meta.campaigns, camp) { camp = it } }
            MainButton(if (act.busy) "Sharing…" else "Share now", enabled = chosen.isNotEmpty() && !act.busy) {
                val body = listOfNotNull("user_ids" to org.json.JSONArray(chosen.toList()), camp?.let { "campaign_id" to it }).toTypedArray()
                act.run(null, { api.write("POST", "/leads/auto-assign", *body) }) { r -> act.say("${r.optInt("updated")} leads given out" + (r.optInt("remaining").takeIf { it > 0 }?.let { ", $it left: run it again" } ?: "")); share = false; onChanged() }
            }
        }
    }
    if (add || edit != null) key(edit?.id) {
        val m = edit
        var name by remember { mutableStateOf(m?.name ?: "") }
        var email by remember { mutableStateOf("") }
        var role by remember { mutableStateOf(m?.role ?: "manager") }
        var active by remember { mutableStateOf(m?.active ?: true) }
        var password by remember { mutableStateOf("") }
        val close = { add = false; edit = null }
        Sheet(if (m == null) "Add a team member" else m.name, m?.email, close) {
            Field("Name", name) { name = it.take(120) }
            if (m == null) Field("Email", email, type = KeyboardType.Email) { email = it.take(190) }
            Group { SelectRow("Role", ROLES, role) { role = it }; if (m != null && m.id != user.id) { Line(); SwitchRow("Can sign in", active) { active = it } } }
            Field(if (m == null) "Password" else "New password (only to change it)", password, secret = true) { password = it.take(200) }
            Small("10 or more characters with letters and numbers.")
            MainButton("Save", enabled = name.trim().length >= 2 && !act.busy && (m != null || (email.contains('@') && password.length >= 10))) {
                act.run("Saved", {
                    if (m == null) api.write("POST", "/users", "name" to name.trim(), "email" to email.trim(), "role" to role, "password" to password)
                    else api.write("PATCH", "/users/${m.id}", *listOfNotNull("name" to name.trim(), "role" to role, "is_active" to active, if (password.isEmpty()) null else "password" to password).toTypedArray())
                }) { password = ""; close(); page.reload(); onChanged() }
            }
            if (m != null && m.id != user.id) SoftButton("Delete this member", Modifier.fillMaxWidth(), danger = true) { delete = m; edit = null }
        }
    }
    delete?.let { m -> Confirm("Delete ${m.name}?", "This login stops working. Their leads lose the owner. This cannot be undone.", "Delete", { delete = null }) { act.run("Member deleted", { api.write("DELETE", "/users/${m.id}") }) { page.reload(); onChanged() } } }
}
