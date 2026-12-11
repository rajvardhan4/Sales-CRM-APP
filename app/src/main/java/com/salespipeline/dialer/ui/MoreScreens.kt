package com.salespipeline.dialer.ui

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

@Composable
fun MoreScreen(user: User, server: String, unsent: Int, version: String, aiEnabled: Boolean, onAsk: () -> Unit, onReports: () -> Unit, onCheck: () -> Unit, onLogout: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    Page("More") {
        Group {
            if (aiEnabled) { Row2("Ask AI", "Questions about leads and calls", onClick = onAsk); Line() }
            Row2("Reports", "Calls and results", onClick = onReports)
            Line(); Row2("Phone check", "Call recording on this phone", onClick = onCheck)
        }
        Group("You") { Row2(user.name, "${user.roleLabel} · ${user.email}"); Line(); Row2("CRM", server.substringAfter("://")); Line(); Row2("App version", version) }
        if (!user.canSendRecordings) Banner("Recordings stay on this phone", "The CRM takes recordings only from managers and admins. Write the result after each call. To send recordings, ask your admin for the Manager role.", Tone.WARN)
        SoftButton("Sign out", Modifier.fillMaxWidth(), danger = true) { sure = true }
    }
    if (sure) AlertDialog(
        { sure = false }, { TextButton({ sure = false; onLogout() }) { Text("Sign out", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ sure = false }) { Text("Cancel") } },
        title = { Text("Sign out?") },
        text = { Text(if (unsent > 0) "Calls not in the CRM yet: $unsent. They stay safe on this phone and continue when you sign in again." else "All calls of this phone are in the CRM.") },
    )
}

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

@Composable
fun AskScreen(m: AskModel, onBack: () -> Unit, onLead: (Long) -> Unit) = Page("Ask AI", onBack) {
    if (m.messages.isEmpty()) Group("Try one of these") {
        listOf("Who should I call first today?", "Who did we talk to today?", "Which leads are the most interested?").forEachIndexed { i, q -> if (i > 0) Line(); Row2(q, onClick = { m.send(q) }) }
    }
    m.messages.forEach { (who, text) ->
        if (who == "user") Text(text, Modifier.padding(start = 40.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primary).padding(14.dp, 10.dp), color = MaterialTheme.colorScheme.onPrimary, fontSize = 16.sp, lineHeight = 22.sp)
        else Group { Answer.lines(text).forEach { l ->
            when (l.kind) {
                AnswerLine.Kind.TITLE -> Text(l.text, Modifier.padding(16.dp, 10.dp, 16.dp, 2.dp), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                AnswerLine.Kind.ROW -> if (l.leadId != null) Row2(l.text, onClick = { onLead(l.leadId) }) else Text("•  ${l.text}", Modifier.padding(16.dp, 5.dp), fontSize = 16.sp, lineHeight = 22.sp)
                AnswerLine.Kind.DETAIL -> Text(l.text, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AnswerLine.Kind.TEXT -> Text(l.text, Modifier.padding(16.dp, 8.dp), fontSize = 16.sp, lineHeight = 22.sp)
            }
        } }
    }
    m.error?.let { Banner("No answer", it, Tone.BAD) }
    if (m.busy) Text("Looking in the CRM…", color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(m.text, { m.text = it }, Modifier.fillMaxWidth(), placeholder = { Text("Type a question") }, maxLines = 4, shape = RoundedCornerShape(24.dp))
    MainButton("Ask", enabled = m.text.isNotBlank() && !m.busy) { m.send() }
    if (m.messages.isNotEmpty()) TextButton({ m.messages = emptyList() }, enabled = !m.busy) { Text("Start a new conversation") }
}

private val PERIODS = listOf("Today" to 0L, "7 days" to 6L, "30 days" to 29L)
private val GROUPS = listOf("ad_name" to "Ad", "campaign" to "Campaign", "platform" to "Platform")

@Composable
fun ReportsScreen(api: CrmApi, onBack: () -> Unit) {
    var period by remember { mutableStateOf(PERIODS[0]) }
    var by by remember { mutableStateOf(GROUPS[0]) }
    val page = load("reports", period to by) {
        val today = LocalDate.now(ZoneId.of("Asia/Kolkata")) // the CRM counts days in India time
        api.reports(by.first, today.minusDays(period.second).toString(), today.toString())
    }
    Page("Reports", onBack) {
        Chips { PERIODS.forEach { p -> Pick(p.first, p == period) { period = p } } }
        Show(page) { (team, rows) ->
            Group("Calls by person") {
                if (team.isEmpty()) Empty("No calls in this time.")
                team.forEachIndexed { i, t -> if (i > 0) Line(); Numbers(t.name, "Calls" to t.calls, "Talked" to t.talked, "Interested" to t.interested, "Meetings" to t.meetings) }
            }
            Chips { GROUPS.forEach { g -> Pick(g.second, g == by) { by = g } } }
            Group("Where good leads come from", foot = "All leads, not only the time chosen above.") {
                if (rows.isEmpty()) Empty("No leads yet.")
                rows.forEachIndexed { i, r -> if (i > 0) Line(); Numbers(r.name, "Leads" to r.leads, "Hot" to r.hot, "Contacted" to r.contacted, "Won" to r.won) }
            }
        }
    }
}

@Composable
private fun Numbers(title: String, vararg n: Pair<String, Int>) = Column(Modifier.padding(16.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
    Row(Modifier.fillMaxWidth()) {
        n.forEach { (label, v) -> Column(Modifier.weight(1f)) { Text("$v", fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Text(label, fontSize = 12.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
    }
}
