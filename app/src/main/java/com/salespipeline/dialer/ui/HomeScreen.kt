package com.salespipeline.dialer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.R
import com.salespipeline.dialer.core.*

@Composable
fun HomeScreen(
    user: User, meta: Meta, data: Loaded<Dashboard>, ready: Readiness, needsResult: Int, waiting: Int,
    onCheck: () -> Unit, onCalls: () -> Unit, onLeads: (String?) -> Unit, onLead: (Long) -> Unit, onCall: (Lead) -> Unit,
) = Page("Hello, ${user.name.substringBefore(' ')}") {
    if (ready !in setOf(Readiness.PHONE, Readiness.APP)) ready.words().let { (text, tone) ->
        Alert(text, if (ready == Readiness.NO_RECORDING) "Write the result after each call." else "Open the phone check", tone, onCheck)
    }
    if (needsResult > 0) Alert(if (needsResult == 1) "1 call needs you" else "$needsResult calls need you", "Tap to write the result", Tone.WARN, onCalls)
    if (waiting > 0) Alert(if (waiting == 1) "1 call is waiting to be sent" else "$waiting calls are waiting to be sent", "It is sent by itself as soon as there is internet", Tone.INFO, onCalls)
    Show(data) { d ->
        val mine = d.today.fold(TeamRow("", 0, 0, 0, 0, 0)) { a, b -> TeamRow("", a.calls + b.calls, a.messages + b.messages, a.talked + b.talked, a.interested + b.interested, a.meetings + b.meetings) }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Figure(d.due, "Due now", Modifier.weight(1f)) { onLeads("due") }
                Figure(d.untouched, "Not called yet", Modifier.weight(1f)) { onLeads("untouched") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Figure(d.hot, "Hot leads", Modifier.weight(1f)) { onLeads("hot") }
                Figure(d.total, "All leads", Modifier.weight(1f)) { onLeads(null) }
            }
        }
        Group(if (user.isManager) "Team today" else "Today") {
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                listOf(mine.calls to "Calls", mine.talked to "Talked", mine.interested to "Interested", mine.meetings to "Meetings").forEach { (n, label) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$n", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        val next = d.next.ifEmpty { d.hotLeads }
        Group(if (d.next.isNotEmpty()) "Call next" else "Hot leads") {
            if (next.isEmpty()) Empty("Nothing is due. Pick a lead from the Leads tab.")
            next.forEachIndexed { i, l -> if (i > 0) Line(); LeadRow(l, meta, { onLead(l.id) }, { onCall(l) }) }
        }
        if (d.due > d.next.size) SoftButton("Show all ${d.due} due leads", Modifier.fillMaxWidth()) { onLeads("due") }
    }
}

@Composable
private fun Alert(title: String, text: String, tone: Tone, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(tone.back()).clickable(role = Role.Button, onClick = onClick).padding(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, color = tone.ink(), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
        Text(text, color = tone.ink(), fontSize = 13.sp, lineHeight = 18.sp)
    }
    Icon(painterResource(R.drawable.ic_chevron), null, tint = tone.ink())
}

@Composable
private fun Figure(n: Int, label: String, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
        .clickable(role = Role.Button, onClick = onClick).padding(16.dp),
) {
    Text("$n", fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
    Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** One lead in a list: who, why now, and a call button. */
@Composable
fun LeadRow(l: Lead, meta: Meta, onOpen: () -> Unit, onCall: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).heightIn(min = 72.dp).padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(l.name, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(
            when {
                l.followUp != null -> followUpWords(l.followUp).first
                l.lastOutcome != null && l.lastContact != null -> "${meta.outcome(l.lastOutcome)} · ${Times.show(l.lastContact)}"
                l.leadDate != null -> "New lead · ${Times.show(l.leadDate)}"
                else -> l.campaign.orEmpty()
            }, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = if (l.followUp != null && Times.isPast(l.followUp)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Badge2(meta.stage(l.stage), Tone.PLAIN); Badge2(scoreWord(l), scoreTone(l.scoreLabel)) }
    }
    if (onCall != null && l.phone != null) FilledIconButton(onCall, Modifier.padding(start = 8.dp).size(48.dp), shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(containerColor = CallGreen, contentColor = Color.White)) {
        Icon(painterResource(R.drawable.ic_call), "Call ${l.name}", Modifier.size(22.dp))
    }
}
