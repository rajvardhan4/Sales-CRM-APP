package com.salespipeline.dialer.ui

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

class Loaded<T>(val data: T?, val error: String?, val loading: Boolean, val reload: () -> Unit)

/** Loads something from the CRM. [refresh] loads again but keeps the old data on the screen; a new [key] starts empty. */
@Composable
fun <T> load(key: Any?, refresh: Any? = null, work: () -> T): Loaded<T> {
    var again by remember { mutableIntStateOf(0) }
    var data by remember(key) { mutableStateOf<T?>(null) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    var loading by remember(key) { mutableStateOf(true) }
    LaunchedEffect(key, refresh, again) {
        loading = true
        val (d, e) = attempt(work)
        if (d != null) data = d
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

@Composable fun Wait() = Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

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
