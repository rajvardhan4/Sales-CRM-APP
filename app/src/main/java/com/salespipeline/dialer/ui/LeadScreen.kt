package com.salespipeline.dialer.ui

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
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

private enum class Open { STAGE, OWNER, FOLLOW_UP, NOTE, CALL, WHATSAPP, EMAIL }

@Composable
fun LeadScreen(api: CrmApi, user: User, meta: Meta, id: Long, refresh: Any?, onBack: () -> Unit, onCall: (Lead) -> Unit, onLead: (Long) -> Unit, onRecording: (Long) -> Unit, open: (Intent) -> Boolean) {
    val page = load("lead/$id", refresh) { api.lead(id) to if (user.canSendRecordings) api.recordings(leadId = id, limit = 20).first else emptyList() }
    var sheet by remember(id) { mutableStateOf<Open?>(null) }
    var menu by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    val act = rememberAct()
    val context = LocalContext.current
    fun mark(stage: String) = act.run("Marked ${meta.stage(stage)}", { api.updateLead(id, mapOf("stage" to stage)) }) { page.reload() }
    fun copy(t: String) { context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("lead", t)); act.say("Copied") }

    Page("Lead", onBack, right = {
        if (page.data != null) Box {
            TopIcon(R.drawable.ic_dots, "More") { menu = true }
            DropdownMenu(menu, { menu = false }) {
                @Composable fun entry(t: String, red: Boolean = false, f: () -> Unit) = DropdownMenuItem({ Text(t, color = if (red) MaterialTheme.colorScheme.error else Color.Unspecified) }, { menu = false; f() })
                entry("Log activity") { sheet = Open.CALL }; entry("Mark as Won") { mark("won") }
                entry("Mark as Lost", true) { mark("lost") }; entry("Mark as Junk", true) { mark("junk") }
                if (user.isAdmin) entry("Delete lead", true) { delete = true }
            }
        }
    }) {
        Show(page) { (d, recordings) ->
            val l = d.lead
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Avatar(l.name, 76.dp)
                Text(l.name, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(listOfNotNull(l.company, l.campaign, l.leadDate?.let { "Lead ${Times.show(it)}" }).joinToString(" · "), fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { StageChip(l.stage, meta.stage(l.stage)); Badge2(scoreWord(l), scoreTone(l.scoreLabel)) }
                l.followUp?.let { f -> followUpWords(f).let { (text, tone) -> Badge2(text, tone) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("Call", R.drawable.ic_call, CallGreen, l.phone != null) { onCall(l) }
                Action("WhatsApp", R.drawable.ic_whatsapp, WhatsAppGreen, l.phone != null) { l.phone?.let { openWhatsApp(context, it) } }
                Action("Email", R.drawable.ic_mail, Color(0xFF2B8CE6), l.email != null) { if (open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", l.email, null)))) sheet = Open.EMAIL }
                Action("Note", R.drawable.ic_note, Color(0xFFF0823C), true) { sheet = Open.NOTE }
            }
            if (l.phone != null || l.email != null || l.website != null) Group {
                var any = false
                l.phone?.let { p -> Row2(PhoneNumbers.pretty(p), "Phone") { TopIcon(R.drawable.ic_copy, "Copy number") { copy(p) } }; any = true }
                l.email?.let { e -> if (any) Line(); Row2(e, "Email") { TopIcon(R.drawable.ic_copy, "Copy email") { copy(e) } }; any = true }
                l.website?.let { w -> if (any) Line(); Row2(w, "Website", onClick = webAddress(w)?.let { u -> { open(Intent(Intent.ACTION_VIEW, Uri.parse(u))); Unit } }) }
            }
            if (recordings.isNotEmpty()) Group("Call recordings", foot = if (recordings.size > 3) "The 3 newest. Tap one for the full transcript." else "Tap one for the full transcript.") {
                recordings.take(3).forEachIndexed { i, r -> if (i > 0) Line(); RecordingCard(api, r) { onRecording(r.id) } }
            }
            Group("Pipeline") {
                Row2("Stage", meta.stage(l.stage), onClick = { sheet = Open.STAGE })
                Line(); Row2("Next follow-up", l.followUp?.let { Times.show(it) } ?: "None", onClick = { sheet = Open.FOLLOW_UP })
                Line(); Row2("Owner", l.owner ?: "Nobody yet", onClick = if (user.isManager || l.ownerId == null) ({ sheet = Open.OWNER }) else null)
                Line(); Row2("Contacted so far", "${l.calls} calls, ${l.messages} messages")
            }
            if (d.answers.isNotEmpty()) Group("Form answers") { d.answers.forEachIndexed { i, (q, a) -> if (i > 0) Line(); Fact(q.replace('_', ' ').replaceFirstChar(Char::uppercase), a.replace('_', ' ')) } }
            Group("History") {
                if (d.activities.isEmpty()) Empty("Nothing yet. Start with a call.")
                d.activities.forEachIndexed { i, a -> if (i > 0) Line(); HistoryRow(a, meta, onRecording) }
            }
            Group("Source") {
                listOfNotNull(
                    l.campaign?.let { "Campaign" to it }, l.ad?.let { "Ad" to it }, l.adset?.let { "Ad set" to it }, l.adCampaign?.let { "Ad campaign" to it },
                    l.platform?.let { "Platform" to (mapOf("ig" to "Instagram", "fb" to "Facebook")[it] ?: it) }, l.leadDate?.let { "Lead date" to Times.show(it) }, "Lead ID" to "#${l.id}",
                ).forEachIndexed { i, (k, v) -> if (i > 0) Line(); Fact(k, v) }
            }
            if (d.reasons.isNotEmpty()) Group("Score: ${l.score} of 100") { d.reasons.forEachIndexed { i, (p, t) -> if (i > 0) Line(); Row2(t) { Text(if (p > 0) "+$p" else "$p") } } }
            if (d.duplicates.isNotEmpty()) Group("Same person on other leads") { d.duplicates.forEachIndexed { i, x -> if (i > 0) Line(); Row2(x.label, onClick = { onLead(x.key.toLong()) }) } }
        }
    }

    if (delete) Confirm("Delete this lead?", "Its history and call recordings are deleted too. This cannot be undone.", "Delete", { delete = false }) { act.run("Lead deleted", { api.write("DELETE", "/leads/$id") }) { onBack() } }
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
        else -> LogSheet(l, meta, when (sheet) { Open.WHATSAPP -> "whatsapp"; Open.EMAIL -> "email"; Open.CALL -> "call"; else -> "note" }, close) { type, outcome, notes, at ->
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

@Composable
private fun RowScope.Action(label: String, icon: Int, color: Color, on: Boolean, onClick: () -> Unit) = Column(
    Modifier.weight(1f).glass(RoundedCornerShape(16.dp)).clickable(on, role = Role.Button, onClick = onClick).padding(vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Icon(painterResource(icon), null, Modifier.size(24.dp), tint = if (on) color else MaterialTheme.colorScheme.outlineVariant)
    Text(label, fontSize = 13.sp, color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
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
private fun HistoryRow(a: Activity, meta: Meta, onRecording: (Long) -> Unit) {
    val title = when (a.type) {
        "stage_change" -> "Stage: ${meta.stage(a.from)} → ${meta.stage(a.to)}"
        "assignment" -> "Given to ${meta.users.firstOrNull { "${it.first}" == a.to }?.second ?: "nobody"}"
        "whatsapp" -> "WhatsApp"
        else -> a.type.replaceFirstChar(Char::uppercase)
    } + (a.outcome?.let { " · ${meta.outcome(it)}" } ?: "")
    val (icon, color) = when (a.type) {
        "call" -> R.drawable.ic_call to CallGreen
        "whatsapp", "sms" -> R.drawable.ic_chat to CallGreen
        "email" -> R.drawable.ic_mail to Color(0xFF2B8CE6)
        "meeting" -> R.drawable.ic_today to Color(0xFFB058E0)
        "stage_change" -> R.drawable.ic_swap to Color(0xFF6A5CFF)
        "assignment" -> R.drawable.ic_person to Color(0xFF8D8CA0)
        else -> R.drawable.ic_note to Color(0xFFF0A020)
    }
    Row2(title, listOfNotNull(a.by, if (a.via in setOf("claude", "online_ai", "local_ai")) "written by AI" else null, a.at?.let { Times.show(it) }).joinToString(" · "), onClick = a.recordingId?.let { id -> { onRecording(id) } }, start = { IconTile(icon, color, 30.dp) })
    a.notes?.let { Text(roman(it), Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp), fontSize = 14.sp, lineHeight = 20.sp) }
}

/** Only normal web pages can be opened, never other kinds of links a lead may have typed. */
private fun webAddress(text: String): String? {
    val u = Uri.parse(if (text.startsWith("http://", true) || text.startsWith("https://", true)) text else "https://$text")
    return if (u.scheme?.lowercase() in setOf("http", "https") && u.host?.contains('.') == true && u.userInfo == null) u.toString() else null
}

val WhatsAppGreen = Color(0xFF25D366)

/** Opens the chat with this number in WhatsApp (or WhatsApp Business), else on the WhatsApp website. Indian 10-digit numbers get +91. */
fun openWhatsApp(context: android.content.Context, phone: String) {
    val d = PhoneNumbers.digits(phone).let { if (it.length == 11 && it.startsWith("0")) it.drop(1) else it }.let { if (it.length == 10) "91$it" else it }
    val uri = Uri.parse("https://wa.me/$d")
    for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b", null)) {
        try { context.startActivity(Intent(Intent.ACTION_VIEW, uri).apply { if (pkg != null) setPackage(pkg) }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return }
        catch (_: android.content.ActivityNotFoundException) {}
    }
    android.widget.Toast.makeText(context, "WhatsApp is not on this phone", android.widget.Toast.LENGTH_LONG).show()
}
