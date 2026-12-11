package com.salespipeline.dialer.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
        Tone.INFO -> if (isSystemInDarkTheme()) Color(0xFF22344F) else Color(0xFFDFE8F6)
    }
}

@Composable fun Tone.ink(): Color = with(MaterialTheme.colorScheme) {
    when (this@ink) {
        Tone.GOOD -> onTertiaryContainer; Tone.BAD -> onErrorContainer; Tone.WARN -> onSecondaryContainer; Tone.PLAIN -> onSurfaceVariant
        Tone.INFO -> if (isSystemInDarkTheme()) Color(0xFFC9DBF7) else Color(0xFF27446E)
    }
}

/** A scrolling page with its title on top. [onBack] shows the back arrow. */
@Composable
fun Page(title: String, onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = if (onBack != null) 6.dp else 20.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onBack, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_back), "Back") }
            Text(title, Modifier.semantics { heading() }, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            content()
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
fun Group(title: String? = null, foot: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (title != null) Text(title, Modifier.padding(start = 4.dp).semantics { heading() }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
        content = content,
    )
    if (foot != null) Text(foot, Modifier.padding(horizontal = 4.dp), fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable fun Line() = HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

@Composable
fun Row2(title: String, text: String? = null, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, end: @Composable RowScope.() -> Unit = {}) = Row(
    modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(title, fontSize = 16.sp, lineHeight = 21.sp)
        if (text != null) Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    end()
    if (onClick != null) Icon(painterResource(R.drawable.ic_chevron), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 54.dp), enabled = enabled, shape = RoundedCornerShape(27.dp)) {
        if (icon != null) { Icon(painterResource(icon), null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }

@Composable
fun SoftButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) =
    FilledTonalButton(
        onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = (if (danger) Tone.BAD else Tone.INFO).back(), contentColor = (if (danger) Tone.BAD else Tone.INFO).ink()),
    ) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
