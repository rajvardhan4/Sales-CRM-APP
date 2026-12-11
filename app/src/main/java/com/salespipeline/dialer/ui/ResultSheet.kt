package com.salespipeline.dialer.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.core.*
import com.salespipeline.dialer.net.CrmApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, text: String? = null, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.background,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column {
            Text(title, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
            if (text != null) Text(text, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }
}

/** Buttons in two columns, one can be chosen. */
@Composable
fun Grid(options: List<Choice>, chosen: String?, onChoose: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    options.chunked(2).forEach { pair ->
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { o ->
                val on = o.key == chosen
                OutlinedButton(
                    { onChoose(o.key) }, Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    ),
                ) { Text(o.label, fontSize = 15.sp, lineHeight = 19.sp, textAlign = TextAlign.Center) }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
fun FollowUpPicker(value: Long?, onChange: (Long?) -> Unit) {
    val context = LocalContext.current
    val quick = remember { Times.followUps() }
    fun pick() {
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(value ?: quick.first { it.first == "Tomorrow" }.second).atZone(zone)
        DatePickerDialog(context, { _, y, m, d ->
            TimePickerDialog(context, { _, h, min -> onChange(ZonedDateTime.of(y, m + 1, d, h, min, 0, 0, zone).toInstant().toEpochMilli()) }, start.hour, start.minute, false).show()
        }, start.year, start.monthValue - 1, start.dayOfMonth).show()
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Follow-up", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Chips {
            Pick("None", value == null) { onChange(null) }
            quick.forEach { (label, at) -> Pick(label, value == at) { onChange(at) } }
            Pick("Pick a date", value != null && quick.none { it.second == value }) { pick() }
        }
        if (value != null) Text(Times.show(value), fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
    }
}

/** What came out of a call without a recording. [notPickedUp] puts the fitting results first. [onSave] returns a problem, or null. */
@Composable
fun ResultSheet(meta: Meta, who: String, notPickedUp: Boolean, onClose: () -> Unit, onSave: suspend (String, String?, Long?) -> String?) {
    var all by remember { mutableStateOf(!notPickedUp) }
    var outcome by remember { mutableStateOf<String?>(null) }
    var notes by remember { mutableStateOf("") }
    var followUp by remember { mutableStateOf<Long?>(null) }
    val (missed, talked) = meta.callOutcomes.partition { it.key in Meta.NOT_REACHED }
    Sheet("Result of the call", who, onClose) {
        Grid(if (!notPickedUp) talked + missed else if (all) missed + talked else missed, outcome) { outcome = it }
        if (!all) TextButton({ all = true }, Modifier.heightIn(min = 48.dp)) { Text("We did talk: show all results") }
        NoteField(notes) { notes = it }
        FollowUpPicker(followUp) { followUp = it }
        Save("Save result", outcome != null) { onSave(outcome!!, notes, followUp) }
    }
}

/** A note or a message for the lead's history. */
@Composable
fun LogSheet(lead: Lead, meta: Meta, type: String, onClose: () -> Unit, onSave: suspend (String, String?, String?, Long?) -> String?) {
    var kind by remember { mutableStateOf(type) }
    var outcome by remember { mutableStateOf(if (type == "whatsapp" || type == "email") "sent" else null) }
    var notes by remember { mutableStateOf("") }
    var followUp by remember { mutableStateOf<Long?>(null) }
    Sheet("Log activity", lead.name, onClose) {
        Segmented(listOf("call" to "Call", "whatsapp" to "WhatsApp", "email" to "Email", "note" to "Note"), kind) { kind = it; outcome = if (it == "whatsapp" || it == "email") "sent" else null }
        if (kind == "call") {
            Small("Calls made with this app are added by themselves. Use this for a call from another phone.")
            Grid(meta.callOutcomes, outcome) { outcome = it }
        } else if (kind != "note") Grid(meta.outcomes.filter { it.key in listOf("sent", "replied", "interested", "meeting_booked", "not_interested") }, outcome) { outcome = it }
        NoteField(notes) { notes = it }
        FollowUpPicker(followUp) { followUp = it }
        Save("Save", if (kind == "note") notes.isNotBlank() else outcome != null) { onSave(kind, outcome, notes, followUp) }
    }
}

@Composable
private fun NoteField(value: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, { onChange(it.take(5000)) }, Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 2, maxLines = 6, shape = RoundedCornerShape(16.dp))

@Composable
fun Save(text: String, enabled: Boolean, work: suspend () -> String?) {
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(busy) { if (busy) { error = work(); busy = false } }
    error?.let { Banner("Not saved", it, Tone.BAD) }
    MainButton(if (busy) "Saving…" else text, enabled = enabled && !busy) { busy = true }
}

/** Finds a lead by name or number. */
@Composable
fun LeadSheet(api: CrmApi, onClose: () -> Unit, onPick: (Lead) -> Unit) {
    var q by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Lead>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { found = emptyList(); return@LaunchedEffect }
        delay(400)
        val (p, e) = attempt { api.leads(mapOf("q" to q.trim()), limit = 12) }
        found = p?.leads.orEmpty(); error = e
    }
    Sheet("Which lead is this?", null, onClose) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Name or number") }, singleLine = true)
        error?.let { Banner("That did not work", it, Tone.BAD) }
        if (found.isNotEmpty()) Group { found.forEachIndexed { i, l -> if (i > 0) Line(); Row2(l.name, listOfNotNull(l.phone?.let(PhoneNumbers::pretty), l.campaign).joinToString(" · "), onClick = { onPick(l) }) } }
        else if (q.trim().length >= 2) Empty("No lead found yet.")
    }
}

/** A number that is on no lead: it may be a personal call, so nothing is sent without asking. */
@Composable
fun UnknownNumberSheet(api: CrmApi, number: String, canAdd: Boolean, onClose: () -> Unit, onLead: (Long, String) -> Unit, onKeep: () -> Unit) {
    var search by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    if (search) { LeadSheet(api, { search = false }) { onLead(it.id, it.name) }; return }
    Sheet("This number is not a lead", PhoneNumbers.pretty(number), onClose) {
        if (canAdd) {
            OutlinedTextField(name, { name = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            Save("Add as a new lead", name.isNotBlank()) { val (id, e) = attempt { api.createLead(name, number) }; if (id != null) onLead(id, name.trim()); e }
        }
        SoftButton("It belongs to another lead", Modifier.fillMaxWidth()) { search = true }
        SoftButton("Personal call: do not send", Modifier.fillMaxWidth()) { onKeep() }
    }
}
