package com.salespipeline.dialer.ui

import androidx.compose.runtime.*
import java.util.Locale
import java.time.format.DateTimeFormatter
import java.time.LocalDateTime
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.R
import com.salespipeline.dialer.core.*
import java.time.LocalTime

class HomeActions(val check: () -> Unit, val calls: () -> Unit, val today: () -> Unit, val leads: (view: String?, stage: String?) -> Unit, val lead: (Long) -> Unit, val call: (Lead) -> Unit, val reports: () -> Unit, val import: () -> Unit)

@Composable
fun HomeScreen(user: User, meta: Meta, data: Loaded<Dashboard>, ready: Readiness, needsResult: Int, waiting: Int, act: HomeActions) {
    // The phone's own clock, checked again every minute so the greeting and date never go stale.
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(60_000 - System.currentTimeMillis() % 60_000); now = LocalDateTime.now() } }
    val hello = now.hour.let { if (it in 4..11) "Good morning" else if (it in 12..16) "Good afternoon" else "Good evening" }
    HomeBody(user, meta, data, ready, needsResult, waiting, act, "$hello · ${now.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH))}")
}

private class Note(val title: String, val text: String, val tone: Tone, val go: () -> Unit)

@Composable
private fun HomeBody(user: User, meta: Meta, data: Loaded<Dashboard>, ready: Readiness, needsResult: Int, waiting: Int, act: HomeActions, hello: String) {
    // Messages that used to sit on top of Home now wait behind the bell.
    val notes = buildList {
        if (ready !in setOf(Readiness.PHONE, Readiness.APP)) ready.words().let { (text, tone) -> add(Note(text, if (ready == Readiness.NO_RECORDING) "Write the result after each call." else "Open the phone check", tone, act.check)) }
        if (needsResult > 0) add(Note(if (needsResult == 1) "1 call needs you" else "$needsResult calls need you", "Tap to write the result", Tone.WARN, act.calls))
        if (waiting > 0) add(Note(if (waiting == 1) "1 call is waiting to be sent" else "$waiting calls are waiting to be sent", "It is sent by itself as soon as there is internet", Tone.INFO, act.calls))
    }
    var bell by remember { mutableStateOf(false) }
    Page(
    "Hi, ${user.name.substringBefore(' ')}", subtitle = hello,
    right = { Bell(notes.size) { bell = true }; TopIcon(R.drawable.ic_history, "Calls on this phone", act.calls); Logo(38.dp); Spacer(Modifier.width(10.dp)) },
) {
    Show(data) { d ->
        if (d.total == 0) {
            Group { Empty("No leads yet.") }
            if (user.isManager) MainButton("Import leads", icon = R.drawable.ic_upload, onClick = act.import)
            return@Show
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Figure(d.due, "Due now", R.drawable.ic_clock, Color(0xFFE5495B), Modifier.weight(1f), act.today)
                Figure(d.untouched, "Not contacted", R.drawable.ic_people, Color(0xFFF0823C), Modifier.weight(1f)) { act.leads("untouched", null) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Figure(d.hot, "Hot leads", R.drawable.ic_flame, Color(0xFFE64E7B), Modifier.weight(1f)) { act.leads("hot", null) }
                Figure(d.total, "Total leads", R.drawable.ic_chart, Color(0xFF6A5CFF), Modifier.weight(1f)) { act.leads(null, null) }
            }
        }
        Pipeline(d) { act.leads(null, it) }
        if (d.perDay.isNotEmpty()) NewLeads(d.perDay)
        val parts = listOf("followup" to d.dueTotal, "not_connected" to d.due - d.dueTotal).map { (g, n) -> Triple(g, n, d.next.filter { it.dueGroup == g }) }.filter { it.third.isNotEmpty() }
        if (parts.isEmpty()) Group("Due now") { Empty("Nothing due. Nice work!") }
        parts.forEachIndexed { i, (g, n, rows) -> Group(dueTitle(g, n), action = if (i == 0 && d.due > d.next.size) "See all" else null, onAction = act.today) { LeadRows(rows, meta, act) } }
        if (d.hotLeads.isNotEmpty()) Group("Hottest open leads", action = "See all", onAction = { act.leads("hot", null) }) { LeadRows(d.hotLeads, meta, act) }
        Group(if (user.isManager) "Team today" else "My day", foot = if (d.today.isNotEmpty()) "Number on the right = leads touched today." else null) {
            if (d.today.isEmpty()) Empty("No calls or messages today yet.")
            d.today.forEachIndexed { i, t -> if (i > 0) Line(); TeamLine(t) }
        }
        if (d.ads.isNotEmpty()) Group("Leads by ad", action = "Reports", onAction = act.reports) {
            val max = d.ads.maxOf { it.leads }.coerceAtLeast(1)
            d.ads.take(5).forEachIndexed { i, a ->
                if (i > 0) Line()
                Column(Modifier.padding(16.dp, 11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row {
                        Text(a.name, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${a.leads}", Modifier.padding(start = 10.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Small("Average score ${a.score} · ${a.hot} hot · ${a.qualified} qualified · ${a.won} won")
                    Meter(a.leads.toFloat() / max)
                }
            }
        }
        Spacer(Modifier.height(64.dp)) // the round dial button floats here
    }
    }
    if (bell) Sheet("Notifications", onClose = { bell = false }) {
        if (notes.isEmpty()) Empty("Nothing needs you right now.")
        notes.forEach { n -> Alert(n.title, n.text, n.tone) { bell = false; n.go() } }
    }
}

@Composable
private fun ColumnScope.LeadRows(rows: List<Lead>, meta: Meta, act: HomeActions) = rows.forEachIndexed { i, l -> if (i > 0) Line(); LeadRow(l, meta, { act.lead(l.id) }, { act.call(l) }) }

@Composable
private fun Pipeline(d: Dashboard, onStage: (String) -> Unit) = Group("Pipeline", foot = "${d.called} called · ${d.messaged} messaged · ${d.wonPct}% won") {
    val shown = d.stages.filter { it.third > 0 }
    if (shown.isNotEmpty()) Row(Modifier.padding(16.dp, 16.dp, 16.dp, 6.dp).fillMaxWidth().height(12.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        shown.forEach { (key, _, n) -> Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(stageColor(key))) }
    }
    d.stages.chunked(2).forEach { pair ->
        Row(Modifier.padding(horizontal = 8.dp)) {
            pair.forEach { (key, label, n) ->
                Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onStage(key) }.heightIn(min = 42.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(stageColor(key)))
                    Text(label, Modifier.weight(1f).padding(horizontal = 8.dp), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("$n", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun NewLeads(days: List<Int>) = Group("New leads", foot = "${days.takeLast(7).sum()} in the last 7 days") {
    val max = (days.maxOrNull() ?: 1).coerceAtLeast(1)
    Row(Modifier.padding(16.dp, 16.dp, 16.dp, 6.dp).fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        days.forEach { n -> Box(Modifier.weight(1f).fillMaxHeight((n.toFloat() / max).coerceAtLeast(0.03f)).clip(RoundedCornerShape(3.dp)).background(if (n == 0) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary)) }
    }
    Row(Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp)) { Small("${days.size} days ago", Modifier.weight(1f)); Small("Today") }
}

@Composable
fun Meter(part: Float) = Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
    Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(MaterialTheme.colorScheme.primary))
}

fun dueTitle(group: String?, n: Int) = (if (group == "followup") "Follow-up due" else "Tried, not connected") + " ($n)"

@Composable fun Small(text: String, modifier: Modifier = Modifier) = Text(text, modifier, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun TeamLine(t: TeamRow) = Row2(t.name, "${t.calls} calls · ${t.messages} messages · ${t.talked} talked · ${t.interested} interested · ${t.meetings} meetings", start = { Avatar(t.name, 38.dp) }) {
    Text("${t.leads}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Bell(count: Int, onClick: () -> Unit) = IconButton(onClick, Modifier.size(48.dp)) {
    BadgedBox({ if (count > 0) Badge { Text("$count") } }) { Icon(painterResource(R.drawable.ic_bell), if (count > 0) "Notifications, $count new" else "Notifications", tint = MaterialTheme.colorScheme.primary) }
}

@Composable
private fun Alert(title: String, text: String, tone: Tone, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(tone.back()).clickable(role = Role.Button, onClick = onClick).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, color = tone.ink(), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
        Text(text, color = tone.ink(), fontSize = 13.sp, lineHeight = 18.sp)
    }
    Icon(painterResource(R.drawable.ic_chevron), null, tint = tone.ink())
}

@Composable
private fun Figure(n: Int, label: String, icon: Int, color: Color, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.glass().clickable(role = Role.Button, onClick = onClick).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Row(verticalAlignment = Alignment.CenterVertically) { IconTile(icon, color, 34.dp); Spacer(Modifier.weight(1f)); Text("$n", fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold) }
    Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** One lead in a list: who, why now, stage, score and a call button. */
@Composable
fun LeadRow(l: Lead, meta: Meta, onOpen: () -> Unit, onCall: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).heightIn(min = 76.dp).padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Avatar(l.name)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(l.name, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val tried = if (l.lastOutcome != null && l.lastContact != null) "${meta.outcome(l.lastOutcome)} · ${Times.show(l.lastContact)}" else null
        val late = l.followUp != null && Times.isPast(l.followUp) && l.dueGroup != "not_connected"
        Text(
            when {
                l.dueGroup == "not_connected" -> tried ?: "Call tried"
                l.followUp != null -> followUpWords(l.followUp).first
                tried != null -> tried
                l.leadDate != null -> "New lead · ${Times.show(l.leadDate)}"
                else -> l.campaign ?: "New lead"
            },
            fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        StageChip(l.stage, meta.stage(l.stage))
    }
    ScoreRing(l.score, l.scoreLabel, 40.dp)
    if (onCall != null && l.phone != null) {
        Spacer(Modifier.width(12.dp))
        // A calm round button with room around it, apart from the score.
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(CallGreen.copy(alpha = if (LocalDark.current) 0.22f else 0.13f)).clickable(role = Role.Button, onClickLabel = "Call ${l.name}", onClick = onCall),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(R.drawable.ic_call), "Call ${l.name}", Modifier.size(21.dp), tint = CallGreen) }
        Spacer(Modifier.width(4.dp))
    }
}
