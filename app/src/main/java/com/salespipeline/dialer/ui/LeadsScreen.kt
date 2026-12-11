package com.salespipeline.dialer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.core.Lead
import com.salespipeline.dialer.core.Meta
import com.salespipeline.dialer.core.User
import com.salespipeline.dialer.net.CrmApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The lead list with its filters. Lives as long as the screen, so coming back from a lead shows the same place. */
class LeadsModel(private val api: CrmApi, private val scope: CoroutineScope) {
    var q by mutableStateOf("")
    var view by mutableStateOf<String?>(null)
    var stage by mutableStateOf<String?>(null)
    var campaign by mutableStateOf<Long?>(null)
    var mine by mutableStateOf(false)
    var items by mutableStateOf<List<Lead>>(emptyList())
    var total by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var started = false
    var list = LazyListState()
    private var job: Job? = null

    private fun filter() = mapOf("q" to q.trim(), "view" to view, "stage" to stage, "campaign_id" to campaign?.toString(), "owner" to if (mine) "me" else null)

    /** A changed filter. [wait]: the user is still typing. */
    fun changed(wait: Boolean = false) { list = LazyListState(); load(if (wait) 400 else 0, 40) }

    /** Same filter, new data, same place. */
    fun refresh() = load(0, items.size.coerceIn(40, 200))

    private fun load(waitMs: Long, limit: Int) {
        started = true
        job?.cancel()
        job = scope.launch {
            delay(waitMs)
            loading = true
            val (page, e) = attempt { api.leads(filter(), limit = limit) }
            if (page != null) { items = page.leads; total = page.total }
            error = e; loading = false
        }
    }

    fun more() {
        if (loading || items.size >= total) return
        job = scope.launch {
            loading = true
            val (page, e) = attempt { api.leads(filter(), offset = items.size) }
            if (page != null) { val known = items.mapTo(HashSet()) { it.id }; items = items + page.leads.filter { it.id !in known }; total = if (page.leads.isEmpty()) items.size else page.total }
            error = e; loading = false
        }
    }
}

@Composable
fun LeadsScreen(m: LeadsModel, user: User, meta: Meta, onLead: (Long) -> Unit, onCall: (Lead) -> Unit) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    LaunchedEffect(Unit) { if (!m.started) m.changed() else m.refresh() }
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 20.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("Leads", Modifier.weight(1f).semantics { heading() }, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        if (m.total > 0) Text("${m.total}", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    OutlinedTextField(
        m.q, { m.q = it; m.changed(wait = true) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text("Name, number or email") }, singleLine = true, shape = RoundedCornerShape(28.dp),
        trailingIcon = if (m.q.isEmpty()) null else ({ TextButton({ m.q = ""; m.changed() }) { Text("Clear") } }),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant),
    )
    Box(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp)) {
        Chips {
            listOf(null to "All", "due" to "Due now", "untouched" to "Not called", "hot" to "Hot").forEach { (k, label) -> Pick(label, m.view == k) { m.view = k; m.changed() } }
            Choose("Stage", meta.stages.map { it.key to it.label }, m.stage) { m.stage = it; m.changed() }
            Pick("My leads", m.mine) { m.mine = !m.mine; m.changed() }
            if (meta.campaigns.size > 1) Choose("Campaign", meta.campaigns, m.campaign) { m.campaign = it; m.changed() }
            Spacer(Modifier.width(8.dp))
        }
    }
    if (m.loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp)) else Spacer(Modifier.height(2.dp))
    LazyColumn(Modifier.fillMaxSize(), state = m.list, contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        m.error?.let { item { Problem(it) { m.refresh() } } }
        if (m.items.isEmpty() && !m.loading && m.error == null) item { Empty("No leads here.") }
        items(m.items, key = { it.id }) { l ->
            Box(Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)) { LeadRow(l, meta, { onLead(l.id) }, { onCall(l) }) }
        }
        if (m.items.size < m.total) item { LaunchedEffect(m.items.size) { m.more() }; Wait() }
    }
}
