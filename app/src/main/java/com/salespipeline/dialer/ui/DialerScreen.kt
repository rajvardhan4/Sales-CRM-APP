package com.salespipeline.dialer.ui

import android.content.ClipboardManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.salespipeline.dialer.R
import com.salespipeline.dialer.core.PhoneNumbers

@Composable
fun DialerScreen(number: String, onNumber: (String) -> Unit, recorderLine: String, recorderTone: Tone, found: String?, onFound: () -> Unit, onBack: (() -> Unit)?, onRecorder: () -> Unit, onCall: () -> Unit) {
    val context = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
        if (onBack != null) IconButton(onBack, Modifier.align(Alignment.TopStart).padding(4.dp).size(48.dp)) { Icon(painterResource(R.drawable.ic_back), "Back", tint = MaterialTheme.colorScheme.primary) }
        val key = min(min(84.dp, (maxWidth - 72.dp) / 3), (maxHeight - 190.dp) / 5.4f)
        Column(Modifier.widthIn(max = 360.dp).fillMaxHeight().padding(bottom = 12.dp + LocalBottomSpace.current), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
            TextButton(onRecorder, Modifier.heightIn(min = 48.dp)) { Badge2(recorderLine, recorderTone) }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
                if (number.isEmpty()) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Enter a number", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({
                        val text = context.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        onNumber(PhoneNumbers.clean(text).take(16))
                    }) { Text("Paste", fontSize = 16.sp) }
                } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        PhoneNumbers.pretty(number), fontSize = if (number.length > 13) 26.sp else 34.sp, fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center, maxLines = 2,
                    )
                    if (found != null) TextButton(onFound) { Text(found, fontSize = 16.sp, maxLines = 1) }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(key * 0.14f), horizontalAlignment = Alignment.CenterHorizontally) {
                for (row in listOf("123", "456", "789")) KeyRow(key) { row.forEach { d -> Key(d.toString(), key) { onNumber(number + d) } } }
                KeyRow(key) {
                    Key("+", key) { if (number.isEmpty()) onNumber("+") }
                    Key("0", key, hold = { if (number.isEmpty()) onNumber("+") }) { onNumber(number + "0") }
                    Key("", key, icon = R.drawable.ic_backspace, name = "Delete last digit", hold = { onNumber("") }) { onNumber(number.dropLast(1)) }
                }
                FilledIconButton(
                    onCall, Modifier.padding(top = 4.dp).size(key), enabled = PhoneNumbers.isCallable(number), shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = CallGreen, contentColor = androidx.compose.ui.graphics.Color.White),
                ) { Icon(painterResource(R.drawable.ic_call), "Call", Modifier.size(key * 0.42f)) }
            }
        }
    }
}

@Composable private fun KeyRow(key: androidx.compose.ui.unit.Dp, content: @Composable RowScope.() -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(key * 0.28f), content = content)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Key(text: String, size: androidx.compose.ui.unit.Dp, icon: Int? = null, name: String = text, hold: (() -> Unit)? = null, onClick: () -> Unit) {
    val touch = LocalHapticFeedback.current
    Box(
        Modifier.size(size).clip(CircleShape).background(if (icon == null) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(role = Role.Button, onLongClick = hold) { touch.performHapticFeedback(HapticFeedbackType.KeyboardTap); onClick() }
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(size * 0.34f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else Text(text, fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Normal)
    }
}
