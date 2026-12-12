package com.salespipeline.dialer.ui

import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.graphics.Color
import com.salespipeline.dialer.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
class LeadsModel(private val api: CrmApi, private val scope: CoroutineScope, val today: Boolean = false) {
    var q by mutableStateOf("")
    var view by mutableStateOf(if (today) "due" else null)
    var stage by mutableStateOf<String?>(null)
    var campaign by mutableStateOf<Long?>(null)
    /** "me", "unassigned" or the number of a team member. */
    var owner by mutableStateOf<String?>(null)
    var score by mutableStateOf<String?>(null)
    var sort by mutableStateOf<String?>(null)
    var dueTotal by mutableIntStateOf(0)
    var items by mutableStateOf<List<Lead>>(emptyList())
    var total by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var started = false
    var list = LazyListState()
    private var job: Job? = null

    val extra: Int get() = listOfNotNull(stage, campaign, owner, score, sort).size
    fun reset(view: String?, stage: String?) { q = ""; this.view = view; this.stage = stage; campaign = null; owner = null; score = null; sort = null; changed() }

    fun filter() = mapOf("q" to q.trim(), "view" to view, "stage" to stage, "campaign_id" to campaign?.toString(), "owner" to owner, "score_label" to score, "sort" to sort)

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
            if (page != null) { items = page.leads; total = page.total; dueTotal = page.dueTotal }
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
fun LeadsScreen(m: LeadsModel, user: User, meta: Meta, onLead: (Long) -> Unit, onCall: (Lead) -> Unit, onAdd: () -> Unit = {}, onExport: () -> Unit = {}) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    var filters by remember { mutableStateOf(false) }
    LaunchedEffect(m) { if (!m.started) m.changed() else m.refresh() }
    TopBar(if (m.today) "Today" else "Leads", subtitle = if (m.today) "Follow-ups due and calls to try again" else if (m.total > 0) "${m.total} leads" else "Your pipeline") {
        if (!m.today) {
            if (user.isManager) { TopIcon(R.drawable.ic_download, "Export as CSV", onExport); TopIcon(R.drawable.ic_plus, "Add a lead", onAdd) }
            BadgedBox({ if (m.extra > 0) Badge { Text("${m.extra}") } }) { TopIcon(R.drawable.ic_filter, "Filters") { filters = true } }
        }
    }
    OutlinedTextField(
        m.q, { m.q = it; m.changed(wait = true) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text("Name, number, email or website", maxLines = 1) }, singleLine = true, shape = RoundedCornerShape(14.dp),
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingIcon = if (m.q.isEmpty()) null else ({ TextButton({ m.q = ""; m.changed() }) { Text("Clear") } }), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedBorderColor = Color.Transparent),
    )
    Box(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp)) {
        Chips {
            (if (m.today) listOf("due" to "Due now", "untouched" to "Never contacted", "hot" to "Hot") else listOf(null to "All", "untouched" to "Not contacted", "followups" to "Follow-ups", "hot" to "Hot"))
                .forEach { (k, label) -> Pick(label, m.view == k) { m.view = k; m.changed() } }
            if (!m.today) Pick("My leads", m.owner == "me") { m.owner = if (m.owner == "me") null else "me"; m.changed() }
            if (m.stage != null) Pick("${if (m.stage == "open") "Open" else meta.stage(m.stage)}  ×", true) { m.stage = null; m.changed() }
            Spacer(Modifier.width(8.dp))
        }
    }
    if (m.loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp)) else Spacer(Modifier.height(2.dp))
    LazyColumn(Modifier.fillMaxSize(), state = m.list, contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp + LocalBottomSpace.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        m.error?.let { item { Problem(it) { m.refresh() } } }
        if (m.items.isEmpty() && m.loading) item { Skeleton(6) }
        if (m.items.isEmpty() && !m.loading && m.error == null) item { Empty(if (m.view == "due") "All caught up. Pick \"Never contacted\" to start fresh calls." else "No leads here.") }
        itemsIndexed(m.items, key = { _, l -> l.id }, contentType = { _, _ -> "lead" }) { i, l ->
            Column {
                if (m.view == "due" && l.dueGroup != null && (i == 0 || m.items[i - 1].dueGroup != l.dueGroup))
                    Text(dueTitle(l.dueGroup, if (l.dueGroup == "followup") m.dueTotal else m.total - m.dueTotal), Modifier.padding(4.dp, if (i == 0) 0.dp else 10.dp, 4.dp, 8.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.glass(RoundedCornerShape(18.dp))) { LeadRow(l, meta, { onLead(l.id) }, { onCall(l) }) }
            }
        }
        if (m.items.size < m.total) item { LaunchedEffect(m.items.size) { m.more() }; Wait() }
    }
    if (filters) FilterSheet(m, user, meta) { filters = false }
}

@Composable
private fun FilterSheet(m: LeadsModel, user: User, meta: Meta, onClose: () -> Unit) = Sheet("Filters", null, onClose) {
    Group {
        SelectRow("Stage", listOf<Pair<String?, String>>(null to "Any", "open" to "Open (not closed)") + meta.stages.map { it.key to it.label }, m.stage) { m.stage = it; m.changed() }
        Line(); SelectRow("Campaign", listOf<Pair<Long?, String>>(null to "All campaigns") + meta.campaigns, m.campaign) { m.campaign = it; m.changed() }
        Line(); SelectRow("Owner", listOf<Pair<String?, String>>(null to "Anyone", "me" to "Me", "unassigned" to "Unassigned") + (if (user.isManager) meta.users.map { "${it.first}" to it.second } else emptyList()), m.owner) { m.owner = it; m.changed() }
        Line(); SelectRow("Score", listOf<Pair<String?, String>>(null to "Any", "hot" to "Hot (${meta.hotFrom}+)", "warm" to "Warm (${meta.warmFrom} to ${meta.hotFrom - 1})", "cold" to "Cold (under ${meta.warmFrom})"), m.score) { m.score = it; m.changed() }
        Line(); SelectRow("Sort", listOf<Pair<String?, String>>(null to "Newest first", "oldest" to "Oldest first", "score" to "Highest score", "followup" to "Follow-up time", "contacted" to "Recently contacted"), m.sort) { m.sort = it; m.changed() }
    }
    if (m.extra > 0) SoftButton("Clear filters", Modifier.fillMaxWidth()) { m.reset(m.view, null); onClose() }
    MainButton("Show ${m.total} leads", onClick = onClose)
}

/** One lead by hand. */
@Composable
fun AddLeadSheet(api: CrmApi, meta: Meta, onClose: () -> Unit, onImport: () -> Unit, onDone: (Long) -> Unit) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var camp by remember { mutableStateOf<Long?>(null) }
    val act = rememberAct()
    Sheet("Add lead", null, onClose) {
        Field("Name", name) { name = it.take(200) }
        Field("Number", phone, type = KeyboardType.Phone) { phone = it.take(30) }
        Group { SelectRow("Campaign", listOf<Pair<Long?, String>>(null to "Added by hand") + meta.campaigns.filter { it.second != "Added by hand" }, camp) { camp = it } }
        MainButton("Add", enabled = name.isNotBlank() && phone.count(Char::isDigit) >= 8 && !act.busy) {
            val body = listOfNotNull("full_name" to name.trim(), "phone" to phone.trim(), camp?.let { "campaign_id" to it }).toTypedArray()
            act.run(null, { api.write("POST", "/leads", *body) }) { act.say(if (it.optBoolean("existing")) "This number is already a lead" else "Lead added"); onDone(it.getLong("id")) }
        }
        SoftButton("Import Excel or CSV instead", Modifier.fillMaxWidth(), onClick = onImport)
    }
}
