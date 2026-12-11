package com.salespipeline.dialer.ui

import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.Image
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.R

enum class Tone { PLAIN, GOOD, BAD, WARN, INFO }

@Composable fun Tone.back(): Color = with(MaterialTheme.colorScheme) {
    when (this@back) {
        Tone.GOOD -> tertiaryContainer; Tone.BAD -> errorContainer; Tone.WARN -> secondaryContainer; Tone.PLAIN -> surfaceVariant
        Tone.INFO -> if (LocalDark.current) Color(0xFF2A2658) else Color(0xFFE9E7FF)
    }
}

@Composable fun Tone.ink(): Color = with(MaterialTheme.colorScheme) {
    when (this@ink) {
        Tone.GOOD -> onTertiaryContainer; Tone.BAD -> onErrorContainer; Tone.WARN -> onSecondaryContainer; Tone.PLAIN -> onSurfaceVariant
        Tone.INFO -> if (LocalDark.current) Color(0xFFD6D2FF) else Color(0xFF3527B5)
    }
}

/** Title bar: big title on the main tabs, small one with a back arrow on deeper pages. */
@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, subtitle: String? = null, right: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = if (onBack != null) 4.dp else 20.dp, end = 8.dp, top = if (onBack != null) 0.dp else 10.dp, bottom = if (onBack != null) 0.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onBack, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_back), "Back", tint = MaterialTheme.colorScheme.primary) }
        Column(Modifier.weight(1f)) {
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(title, Modifier.semantics { heading() }, fontSize = if (onBack != null) 19.sp else 30.sp, lineHeight = if (onBack != null) 25.sp else 36.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, letterSpacing = if (onBack != null) 0.sp else (-0.5).sp)
        }
        right()
    }

@Composable
fun TopIcon(@DrawableRes icon: Int, label: String, onClick: () -> Unit) = IconButton(onClick, Modifier.size(48.dp)) { Icon(painterResource(icon), label, tint = MaterialTheme.colorScheme.primary) }

/** A scrolling page with its title on top. [onBack] shows the back arrow. */
@Composable
fun Page(title: String, onBack: (() -> Unit)? = null, subtitle: String? = null, right: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(title, onBack, subtitle, right)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            content()
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** Coloured circle with the first letters of a name. */
@Composable
fun Avatar(name: String, size: Dp = 42.dp) {
    val c = colorFor(name)
    val letters = remember(name) { name.split(' ').filter { it.firstOrNull()?.isLetter() == true }.let { w -> listOfNotNull(w.firstOrNull(), w.drop(1).lastOrNull()).joinToString("") { it.take(1).uppercase() } }.ifEmpty { "#" } }
    Box(Modifier.size(size).clip(CircleShape).background(c.copy(alpha = if (LocalDark.current) 0.28f else 0.15f)), contentAlignment = Alignment.Center) {
        Text(letters, color = if (LocalDark.current) lerp(c, Color.White, 0.45f) else lerp(c, Color.Black, 0.25f), fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Score as a ring that fills up. */
@Composable
fun ScoreRing(score: Int, label: String, size: Dp = 38.dp) {
    val c = when (label) { "hot" -> Color(0xFFE5495B); "warm" -> Color(0xFFF0A020); else -> MaterialTheme.colorScheme.outline }
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(Modifier.size(size).semantics { contentDescription = "Score $score, $label" }.drawBehind {
        val w = 3.5.dp.toPx(); val s = Size(this.size.width - w, this.size.height - w); val o = Offset(w / 2, w / 2)
        drawArc(track, 0f, 360f, false, o, s, style = Stroke(w)); drawArc(c, -90f, 3.6f * score.coerceIn(0, 100), false, o, s, style = Stroke(w, cap = StrokeCap.Round))
    }, contentAlignment = Alignment.Center) { Text("$score", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun StageChip(key: String, label: String) {
    val c = stageColor(key)
    Text(label, Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = if (LocalDark.current) 0.25f else 0.14f)).padding(horizontal = 9.dp, vertical = 3.dp),
        color = if (LocalDark.current) lerp(c, Color.White, 0.5f) else lerp(c, Color.Black, 0.4f), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
}

/** White icon on a coloured tile, as in a settings list. */
@Composable
fun IconTile(@DrawableRes icon: Int, color: Color, size: Dp = 32.dp) = Box(Modifier.size(size).clip(RoundedCornerShape(size / 3.6f)).background(color), contentAlignment = Alignment.Center) {
    Icon(painterResource(icon), null, Modifier.size(size * 0.6f), tint = Color.White)
}

/** The app's logo. */
@Composable
fun Logo(size: Dp) = Box(Modifier.size(size).clip(RoundedCornerShape(size / 3.8f)).background(Brush.linearGradient(listOf(Color(0xFF6A5CFF), Color(0xFF3A2BC4)))), contentAlignment = Alignment.Center) {
    Image(painterResource(R.drawable.ic_launcher_fg), null, Modifier.requiredSize(size * 1.45f))
}

@Composable
fun <K> Segmented(options: List<Pair<K, String>>, chosen: K, onChoose: (K) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(3.dp),
) {
    options.forEach { (k, label) ->
        val on = k == chosen
        Box(
            Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).background(if (on) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)
                .selectable(on, role = Role.Tab) { onChoose(k) }.padding(horizontal = 4.dp, vertical = 8.dp), contentAlignment = Alignment.Center,
        ) { Text(label, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun Group(title: String? = null, foot: String? = null, action: String? = null, onAction: () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (title != null) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
        if (action != null) Text(action, Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onAction).padding(8.dp, 6.dp), fontSize = 15.sp, color = MaterialTheme.colorScheme.primary)
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface),
        content = content,
    )
    if (foot != null) Text(foot, Modifier.padding(horizontal = 4.dp), fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable fun Line() = HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

@Composable
fun Row2(title: String, text: String? = null, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, start: (@Composable () -> Unit)? = null, danger: Boolean = false, end: @Composable RowScope.() -> Unit = {}) = Row(
    modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    start?.invoke()
    Column(Modifier.weight(1f)) {
        Text(title, fontSize = 16.sp, lineHeight = 21.sp, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified)
        if (text != null) Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    end()
    if (onClick != null && !danger) Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
}

@Composable
fun Badge2(text: String, tone: Tone) = Text(
    text, Modifier.clip(RoundedCornerShape(50)).background(tone.back()).padding(horizontal = 10.dp, vertical = 4.dp),
    color = tone.ink(), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
)

@Composable
fun Banner(title: String, text: String, tone: Tone) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(tone.back()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    Text(title, color = tone.ink(), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
    Text(text, color = tone.ink(), fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, @DrawableRes icon: Int? = null, onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 54.dp), enabled = enabled, shape = RoundedCornerShape(16.dp)) {
        if (icon != null) { Icon(painterResource(icon), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }

@Composable
fun SoftButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) =
    FilledTonalButton(
        onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = (if (danger) Tone.BAD else Tone.INFO).back(), contentColor = (if (danger) Tone.BAD else Tone.INFO).ink()),
    ) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
