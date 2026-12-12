package com.salespipeline.dialer.ui

import com.salespipeline.dialer.R
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.core.*
import com.salespipeline.dialer.net.CrmApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** The conversation lives only in memory: it is gone when the app is closed. */
class AskModel(private val api: CrmApi, private val scope: CoroutineScope) {
    var messages by mutableStateOf<List<Pair<String, String>>>(emptyList())
    var text by mutableStateOf("")
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    fun send(question: String = text) {
        val q = question.trim().take(2000)
        if (q.isEmpty() || busy) return
        text = ""; error = null; busy = true
        messages = messages + ("user" to q)
        scope.launch {
            // At most 20 turns, starting with a question.
            val turns = messages.takeLast(19).dropWhile { it.first != "user" }.map { it.first to it.second.take(3900) }
            val (a, e) = attempt { api.ask(turns.dropLast(1) + (turns.last().first to turns.last().second + "\n\nPlease answer in simple English only.")) }
            if (a != null) messages = messages + ("assistant" to a) else { messages = messages.dropLast(1); text = q; error = e }
            busy = false
        }
    }
}

private val QUESTIONS = listOf("Who should I call first today?", "Which leads are the most interested?", "How is the team doing today?", "Which ad brings the best leads?", "What do customers worry about most?")

@Composable
fun AskScreen(m: AskModel, onLead: (Long) -> Unit) = Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
    TopBar("Ask AI", subtitle = "Knows your leads and calls, changes nothing") { if (m.messages.isNotEmpty()) TextButton({ m.messages = emptyList() }, enabled = !m.busy) { Text("New chat") } }
    val scroll = rememberScrollState()
    LaunchedEffect(m.messages.size, m.busy) { scroll.animateScrollTo(scroll.maxValue) }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (m.messages.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(R.drawable.ic_ai, Color(0xFF6A5CFF), 64.dp)
                Text("What do you want to know?", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Group { QUESTIONS.forEachIndexed { i, q -> if (i > 0) Line(); Row2(q, onClick = { m.send(q) }) } }
        }
        m.messages.forEach { (who, text) ->
            if (who == "user") Box(Modifier.fillMaxWidth().padding(start = 48.dp), contentAlignment = Alignment.CenterEnd) {
                Text(text, Modifier.clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(MaterialTheme.colorScheme.primary).padding(14.dp, 10.dp), color = MaterialTheme.colorScheme.onPrimary, fontSize = 16.sp, lineHeight = 22.sp)
            } else Group {
                Spacer(Modifier.height(6.dp))
                remember(text) { Answer.lines(text) }.forEach { l ->
                    when (l.kind) {
                        AnswerLine.Kind.TITLE -> Text(l.text, Modifier.padding(16.dp, 8.dp, 16.dp, 2.dp), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        AnswerLine.Kind.ROW -> if (l.leadId != null) Row2(l.text, onClick = { onLead(l.leadId) }) else Text("•  ${l.text}", Modifier.padding(16.dp, 5.dp), fontSize = 16.sp, lineHeight = 22.sp)
                        AnswerLine.Kind.DETAIL -> Text(l.text, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AnswerLine.Kind.TEXT -> Text(l.text, Modifier.padding(16.dp, 6.dp), fontSize = 16.sp, lineHeight = 22.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
        if (m.busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Small("Looking in the CRM…") }
        m.error?.let { Banner("No answer", it, Tone.BAD) }
        Spacer(Modifier.height(4.dp))
    }
    Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp + LocalBottomSpace.current), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            m.text, { m.text = it }, Modifier.weight(1f), placeholder = { Text("Ask a question") }, maxLines = 4, shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant),
        )
        FilledIconButton({ m.send() }, Modifier.size(54.dp), enabled = m.text.isNotBlank() && !m.busy) { Icon(painterResource(R.drawable.ic_up), "Send") }
    }
}

private val PERIODS = listOf("Today" to 0L, "7 days" to 6L, "30 days" to 29L, "All" to null)
private val GROUPS = listOf("ad_name" to "Ad", "adset_name" to "Ad set", "source_campaign" to "Ad campaign", "platform" to "Platform", "campaign" to "Campaign")

@Composable
fun ReportsScreen(api: CrmApi, meta: Meta) {
    var period by remember { mutableStateOf(PERIODS[1]) }
    var by by remember { mutableStateOf(GROUPS[0]) }
    var camp by remember { mutableStateOf<Long?>(null) }
    val page = load("reports", Triple(period, by, camp)) {
        val today = LocalDate.now(ZoneId.of("Asia/Kolkata")) // the CRM counts days in India time
        api.reports(by.first, period.second?.let { today.minusDays(it).toString() }, period.second?.let { today.toString() }, camp?.toString())
    }
    Page("Reports") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Segmented(PERIODS.map { it to it.first }, period) { period = it }
            if (meta.campaigns.size > 1) Chips { Choose("All campaigns", meta.campaigns, camp) { camp = it } }
        }
        Show(page) { (team, rows) ->
            Group("Team", foot = if (team.isNotEmpty()) "Number on the right = leads touched." else null) {
                if (team.isEmpty()) Empty("No calls or messages in this time.")
                team.forEachIndexed { i, t -> if (i > 0) Line(); TeamLine(t) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Small("Compare leads by"); Chips { GROUPS.forEach { g -> Pick(g.second, g == by) { by = g } } } }
            Group("Lead quality", foot = "All leads of the source, not only the time chosen above.") {
                if (rows.isEmpty()) Empty("No leads yet.")
                val max = rows.maxOfOrNull { it.leads }?.coerceAtLeast(1) ?: 1
                rows.forEachIndexed { i, r ->
                    if (i > 0) Line()
                    Column(Modifier.padding(16.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(r.name, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                        Meter(r.leads.toFloat() / max)
                        Numbers("Leads" to r.leads, "Avg score" to r.score, "Hot" to r.hot, "Contacted" to r.contacted)
                        Numbers("Qualified" to r.qualified, "Meetings" to r.meetings, "Won" to r.won, "Junk" to r.junk)
                    }
                }
            }
        }
    }
}

@Composable
private fun Numbers(vararg n: Pair<String, Int>) = Row(Modifier.fillMaxWidth()) {
    n.forEach { (label, v) -> Column(Modifier.weight(1f)) { Text("$v", fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text(label, fontSize = 12.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
}
