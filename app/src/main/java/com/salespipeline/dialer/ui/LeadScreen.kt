package com.salespipeline.dialer.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.R
import com.salespipeline.dialer.core.*
import com.salespipeline.dialer.net.CrmApi

private enum class Open { STAGE, OWNER, FOLLOW_UP, NOTE, WHATSAPP, EMAIL }

@Composable
fun LeadScreen(api: CrmApi, user: User, meta: Meta, id: Long, refresh: Any?, onBack: () -> Unit, onCall: (Lead) -> Unit, onLead: (Long) -> Unit, open: (Intent) -> Boolean) {
    val page = load(id, refresh) { api.lead(id) to if (user.canSendRecordings) api.recordings(leadId = id, limit = 20).first else emptyList() }
    var sheet by remember(id) { mutableStateOf<Open?>(null) }
    var transcript by remember(id) { mutableStateOf<Long?>(null) }

    Page(page.data?.first?.lead?.name ?: "Lead", onBack) {
        Show(page) { (d, recordings) ->
            val l = d.lead
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOfNotNull(l.company, l.campaign).joinToString(" · ").takeIf { it.isNotEmpty() }?.let { Text(it, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Badge2(meta.stage(l.stage), Tone.INFO); Badge2(scoreWord(l), scoreTone(l.scoreLabel)) }
                l.followUp?.let { f -> followUpWords(f).let { (text, tone) -> Badge2(text, tone) } }
            }
            if (l.phone != null) MainButton("Call ${PhoneNumbers.pretty(l.phone)}", icon = R.drawable.ic_call) { onCall(l) }
            else Banner("No phone number", "This lead has no phone number in the CRM.", Tone.WARN)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (l.phone != null) SoftButton("WhatsApp", Modifier.weight(1f)) { if (open(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${PhoneNumbers.digits(l.phone)}")))) sheet = Open.WHATSAPP }
                SoftButton("Add note", Modifier.weight(1f)) { sheet = Open.NOTE }
            }
            Group("Progress") {
                Row2("Stage", meta.stage(l.stage), onClick = { sheet = Open.STAGE })
                Line(); Row2("Next follow-up", l.followUp?.let { Times.show(it) } ?: "None", onClick = { sheet = Open.FOLLOW_UP })
                Line(); Row2("Owner", l.owner ?: "Nobody yet", onClick = if (user.isManager || l.ownerId == null) ({ sheet = Open.OWNER }) else null)
                Line(); Row2("Contacted so far", "${l.calls} calls, ${l.messages} messages")
            }
            if (d.answers.isNotEmpty()) Group("Form answers") { d.answers.forEachIndexed { i, (q, a) -> if (i > 0) Line(); Fact(q.replace('_', ' ').replaceFirstChar(Char::uppercase), a.replace('_', ' ')) } }
            if (recordings.isNotEmpty()) Group("Recorded calls") {
                recordings.forEachIndexed { i, r ->
                    if (i > 0) Line()
                    Row2(r.calledAt?.let { Times.show(it) } ?: "Recording", listOfNotNull(r.seconds?.let { clock(it * 1000L) }, r.by).joinToString(" · "), onClick = { transcript = r.id }) { recordingWords(r.status, r.verdict).let { (t, tone) -> Badge2(t, tone) } }
                }
            }
            Group("History") {
                if (d.activities.isEmpty()) Empty("Nothing yet. Start with a call.")
                d.activities.forEachIndexed { i, a -> if (i > 0) Line(); HistoryRow(a, meta) }
            }
            Group("Contact") {
                var any = false
                if (l.email != null) { Row2("Email", l.email, onClick = { if (open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", l.email, null)))) sheet = Open.EMAIL }); any = true }
                if (l.website != null) { if (any) Line(); Row2("Website", l.website, onClick = webAddress(l.website)?.let { w -> { open(Intent(Intent.ACTION_VIEW, Uri.parse(w))); Unit } }); any = true }
                listOfNotNull(l.platform?.let { "Platform" to (mapOf("ig" to "Instagram", "fb" to "Facebook")[it] ?: it) }, l.ad?.let { "Ad" to it }, l.leadDate?.let { "Lead date" to Times.show(it) })
                    .forEach { (k, v) -> if (any) Line(); Fact(k, v); any = true }
            }
            if (d.reasons.isNotEmpty()) Group("Score: ${l.score} of 100") { d.reasons.forEachIndexed { i, (p, t) -> if (i > 0) Line(); Row2(t) { Text(if (p > 0) "+$p" else "$p") } } }
            if (d.duplicates.isNotEmpty()) Group("Same person on other leads") { d.duplicates.forEachIndexed { i, x -> if (i > 0) Line(); Row2(x.label, onClick = { onLead(x.key.toLong()) }) } }
        }
    }

    transcript?.let { RecordingSheet(api, it) { transcript = null } }
    val l = page.data?.first?.lead ?: return
    val close = { sheet = null }
    suspend fun change(what: Map<String, Any?>): String? = attempt { api.updateLead(id, what) }.second.also { if (it == null) { close(); page.reload() } }
    when (sheet) {
        null -> {}
        Open.STAGE -> PickSheet("Move to stage", l.name, meta.stages, l.stage, close) { change(mapOf("stage" to it)) }
        Open.OWNER -> if (user.isManager) PickSheet("Who takes care of this lead?", l.name, listOf(Choice("0", "Nobody")) + meta.users.map { Choice("${it.first}", it.second) }, "${l.ownerId ?: 0}", close) { k -> change(mapOf("owner_id" to k.toLong().takeIf { it > 0 })) }
        else PickSheet("Take this lead?", l.name, listOf(Choice("me", "Yes, it is mine")), null, close) { change(mapOf("owner_id" to user.id)) }
        Open.FOLLOW_UP -> {
            var at by remember { mutableStateOf(l.followUp) }
            Sheet("Next follow-up", l.name, close) { FollowUpPicker(at) { at = it }; Save("Save", at != l.followUp) { change(mapOf("next_followup_at" to at?.let(Times::iso))) } }
        }
        else -> LogSheet(l, meta, when (sheet) { Open.WHATSAPP -> "whatsapp"; Open.EMAIL -> "email"; else -> "note" }, close) { type, outcome, notes, at ->
            attempt { api.logActivity(id, type, outcome, notes, at) }.second.also { if (it == null) { close(); page.reload() } }
        }
    }
}

/** How far the CRM is with a recording. */
fun recordingWords(status: String?, verdict: String?): Pair<String, Tone> = when (status) {
    "done" -> (Recording.verdictLabel(verdict) ?: "Done") to verdictTone(verdict)
    "failed" -> "Transcript failed" to Tone.BAD
    "transcribed", "analyzing" -> "AI is reading the call" to Tone.INFO
    else -> "Making the transcript" to Tone.INFO
}

/** Result and transcript of one recorded call, as the CRM made them. */
@Composable
fun RecordingSheet(api: CrmApi, id: Long, onClose: () -> Unit) {
    val page = load(id) { api.recording(id) }
    Sheet("Recorded call", page.data?.calledAt?.let { Times.show(it) }, onClose) {
        Show(page) { r ->
            recordingWords(r.status, r.verdict).let { (t, tone) -> Badge2(t, tone) }
            if (r.error != null && r.status != "done") Banner("Please note", r.error, Tone.WARN)
            if (r.summary != null) Group("Result") {
                Fact("Summary", r.summary)
                if (r.points.isNotEmpty()) { Line(); Fact("What the customer said", r.points.joinToString("\n") { "• $it" }) }
                if (r.objections.isNotEmpty()) { Line(); Fact("Doubts", r.objections.joinToString("\n") { "• $it" }) }
                if (r.nextStep != null) { Line(); Fact("Next step", r.nextStep) }
            }
            if (r.transcript != null) Group("Transcript") { Text(r.transcript.ifBlank { "No words were recognised." }, Modifier.padding(16.dp), fontSize = 15.sp, lineHeight = 23.sp) }
        }
    }
}

@Composable
private fun PickSheet(title: String, who: String, options: List<Choice>, now: String?, onClose: () -> Unit, onPick: suspend (String) -> String?) {
    var chosen by remember { mutableStateOf(now) }
    Sheet(title, who, onClose) { Grid(options, chosen) { chosen = it }; Save("Save", chosen != null && chosen != now) { onPick(chosen!!) } }
}

@Composable
fun Fact(title: String, text: String) = Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
    Text(title, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(text, fontSize = 16.sp, lineHeight = 22.sp)
}

@Composable
private fun HistoryRow(a: Activity, meta: Meta) {
    val title = when (a.type) {
        "stage_change" -> "Stage: ${meta.stage(a.from)} → ${meta.stage(a.to)}"
        "assignment" -> "Given to ${meta.users.firstOrNull { "${it.first}" == a.to }?.second ?: "nobody"}"
        "whatsapp" -> "WhatsApp"
        else -> a.type.replaceFirstChar(Char::uppercase)
    } + (a.outcome?.let { " · ${meta.outcome(it)}" } ?: "")
    Row2(title, listOfNotNull(a.by, if (a.via in setOf("claude", "online_ai", "local_ai")) "written by AI" else null, a.at?.let { Times.show(it) }).joinToString(" · "))
    a.notes?.let { Text(it, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), fontSize = 14.sp, lineHeight = 20.sp) }
}

/** Only normal web pages can be opened, never other kinds of links a lead may have typed. */
private fun webAddress(text: String): String? {
    val u = Uri.parse(if (text.startsWith("http://", true) || text.startsWith("https://", true)) text else "https://$text")
    return if (u.scheme?.lowercase() in setOf("http", "https") && u.host?.contains('.') == true && u.userInfo == null) u.toString() else null
}
