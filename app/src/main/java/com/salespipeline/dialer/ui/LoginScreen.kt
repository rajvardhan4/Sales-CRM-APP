package com.salespipeline.dialer.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(startAddress: String, startEmail: String, message: String?, login: (String, String, String) -> Unit, onDone: (String, String) -> Unit, onCheck: () -> Unit) = Page("Sign in") {
    var address by rememberSaveable { mutableStateOf(startAddress) }
    var email by rememberSaveable { mutableStateOf(startEmail) }
    var password by remember { mutableStateOf("") } // never saved, not even when Android restarts the screen
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var editAddress by rememberSaveable { mutableStateOf(startAddress.isEmpty()) }
    val scope = rememberCoroutineScope()
    val ready = !busy && address.isNotBlank() && email.isNotBlank() && password.isNotEmpty()
    fun go() {
        if (!ready) return
        busy = true; error = null
        scope.launch {
            val (_, e) = attempt { login(address, email, password) }
            busy = false
            if (e == null) { password = ""; onDone(address, email.trim()) } else error = e
        }
    }

    Text("Use the same login as on the CRM website.", fontSize = 16.sp, lineHeight = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    (error ?: message)?.let { Banner(if (error != null) "Could not sign in" else "Signed out", it, if (error != null) Tone.BAD else Tone.INFO) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (editAddress) OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), label = { Text("CRM address") }, placeholder = { Text("https://") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next))
        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Username }, label = { Text("Email or username") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next))
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Password }, label = { Text("Password") }, singleLine = true,
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { TextButton({ show = !show }) { Text(if (show) "Hide" else "Show") } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { go() }))
    }
    MainButton(if (busy) "Signing in…" else "Sign in", enabled = ready) { go() }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Column {
        if (!editAddress) TextButton({ editAddress = true }, Modifier.heightIn(min = 48.dp)) { Text("Change CRM address") }
        TextButton(onCheck, Modifier.heightIn(min = 48.dp)) { Text("Check call recording on this phone") }
    }
}
