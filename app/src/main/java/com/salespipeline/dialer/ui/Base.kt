package com.salespipeline.dialer.ui

import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.*
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.core.Lead
import com.salespipeline.dialer.core.Times
import com.salespipeline.dialer.net.ApiError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Runs [work] in the background. Returns the result, or the problem in words for the user. */
suspend fun <T> attempt(work: () -> T): Pair<T?, String?> = withContext(Dispatchers.IO) {
    try { work() to null } catch (e: CancellationException) { throw e } catch (e: ApiError) { null to e.message } catch (e: Exception) {
        android.util.Log.w("SalesDialer", "unexpected: ${e.javaClass.simpleName}"); null to "Something went wrong. Please try again."
    }
}

/** What was shown last, so a page that is opened again is there at once while the new data loads. In memory only; emptied at sign-out. */
object Cache { val pages = java.util.concurrent.ConcurrentHashMap<Any, Any>() }

class Loaded<T>(val data: T?, val error: String?, val loading: Boolean, val reload: () -> Unit)

/** Loads something from the CRM. [refresh] loads again but keeps the old data on the screen; a new [key] starts empty. */
@Composable
fun <T : Any> load(key: Any, refresh: Any? = null, work: () -> T): Loaded<T> {
    var again by remember { mutableIntStateOf(0) }
    @Suppress("UNCHECKED_CAST")
    var data by remember(key) { mutableStateOf(Cache.pages[key] as T?) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    var loading by remember(key) { mutableStateOf(true) }
    LaunchedEffect(key, refresh, again) {
        loading = true
        val (d, e) = attempt(work)
        if (d != null) { data = d; Cache.pages[key] = d }
        error = e; loading = false
    }
    return Loaded(data, error, loading) { again++ }
}

/** Spinner, problem with a retry button, or the data. */
@Composable
fun <T> Show(l: Loaded<T>, content: @Composable (T) -> Unit) {
    val d = l.data
    if (l.error != null) Problem(l.error, l.reload)
    if (d != null) content(d) else if (l.loading) Wait()
}

/** While a page loads: grey shapes where the rows will be, gently pulsing. Light: no pictures, one shared animation. */
@Composable fun Wait() = Skeleton(3)

@Composable
fun Skeleton(rows: Int = 4) {
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(0.45f, 0.9f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "pulse")
    val shade = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    Column(Modifier.fillMaxWidth().glass().graphicsLayer { alpha = pulse }.semantics { contentDescription = "Loading" }) {
        repeat(rows) { i ->
            if (i > 0) Line()
            Row(Modifier.fillMaxWidth().padding(14.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(shade))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(if (i % 2 == 0) 0.62f else 0.5f).height(13.dp).clip(RoundedCornerShape(6.dp)).background(shade))
                    Box(Modifier.fillMaxWidth(if (i % 2 == 0) 0.4f else 0.55f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(shade))
                }
                Box(Modifier.size(36.dp).clip(CircleShape).background(shade))
            }
        }
    }
}

@Composable
fun Problem(text: String, onRetry: (() -> Unit)? = null) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Banner("That did not work", text, Tone.BAD)
    if (onRetry != null) SoftButton("Try again", Modifier.fillMaxWidth(), onClick = onRetry)
}

@Composable fun Empty(text: String) = Text(text, Modifier.fillMaxWidth().padding(28.dp), textAlign = TextAlign.Center, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun Chips(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
fun Pick(text: String, on: Boolean, onClick: () -> Unit) = FilterChip(
    on, onClick, { Text(text, fontSize = 14.sp) }, Modifier.heightIn(min = 40.dp), shape = RoundedCornerShape(20.dp),
    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary, selectedLabelColor = MaterialTheme.colorScheme.onPrimary),
)

/** A chip that opens a list. The first entry clears the choice. */
@Composable
fun <K> Choose(all: String, options: List<Pair<K, String>>, chosen: K?, onChoose: (K?) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    Pick((options.firstOrNull { it.first == chosen }?.second ?: all) + " ▾", chosen != null) { open = true }
    DropdownMenu(open, { open = false }) {
        DropdownMenuItem({ Text(all) }, { open = false; onChoose(null) })
        options.forEach { (k, label) -> DropdownMenuItem({ Text(label) }, { open = false; onChoose(k) }) }
    }
}

fun scoreTone(label: String) = when (label) { "hot" -> Tone.BAD; "warm" -> Tone.WARN; else -> Tone.PLAIN }
fun scoreWord(l: Lead) = "${l.scoreLabel.replaceFirstChar(Char::uppercase)} ${l.score}"

fun followUpWords(ms: Long): Pair<String, Tone> = if (Times.isPast(ms)) "Due: ${Times.show(ms)}" to Tone.BAD else "Follow-up: ${Times.show(ms)}" to Tone.INFO

fun verdictTone(v: String?) = when (v) { "hot" -> Tone.BAD; "follow_up" -> Tone.WARN; null -> Tone.INFO; else -> Tone.PLAIN }

// ---- forms ----

/** Runs things the user started: one at a time, with a short message about how it went. */
class Act(private val scope: kotlinx.coroutines.CoroutineScope, private val context: android.content.Context) {
    var busy by mutableStateOf(false)
    fun say(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
    fun <T> run(done: String?, work: () -> T, then: (T) -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            val (r, e) = attempt(work)
            busy = false
            if (e != null) say(e) else { if (done != null) say(done); @Suppress("UNCHECKED_CAST") then(r as T) }
        }
    }
}

@Composable
fun rememberAct(): Act { val s = rememberCoroutineScope(); val c = androidx.compose.ui.platform.LocalContext.current.applicationContext; return remember { Act(s, c) } }

@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier, hint: String? = null, secret: Boolean = false, type: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text, lines: Int = 1, onChange: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, placeholder = hint?.let { { Text(it) } }, singleLine = lines == 1, minLines = lines, shape = RoundedCornerShape(14.dp),
        visualTransformation = if (secret && !show) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = if (secret) androidx.compose.ui.text.input.KeyboardType.Password else type),
        trailingIcon = if (secret) ({ TextButton({ show = !show }) { Text(if (show) "Hide" else "Show") } }) else null,
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant),
    )
}

@Composable
fun SwitchRow(title: String, on: Boolean, text: String? = null, onChange: (Boolean) -> Unit) = Row2(title, text, Modifier.clickable { onChange(!on) }) { Switch(on, onChange) }

/** A row that opens a list of choices. */
@Composable
fun <K> SelectRow(title: String, options: List<Pair<K, String>>, chosen: K, onChoose: (K) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    Row2(title, onClick = { open = true }) { Text(options.firstOrNull { it.first == chosen }?.second ?: "Choose", Modifier.widthIn(max = 190.dp), fontSize = 15.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    DropdownMenu(open, { open = false }) { options.forEach { (k, label) -> DropdownMenuItem({ Text(label) }, { open = false; onChoose(k) }) } }
}

@Composable
fun Confirm(title: String, text: String, button: String, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onClose, { TextButton({ onClose(); onYes() }) { Text(button, color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(onClose) { Text("Cancel") } }, title = { Text(title) }, text = { Text(text) },
)
