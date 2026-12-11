package com.salespipeline.dialer.ui

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
fun LoginScreen(startAddress: String, startEmail: String, message: String?, login: (String, String, String) -> Unit, forgot: (String, String) -> Unit, onDone: (String, String) -> Unit, onCheck: () -> Unit) = Column(
    Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
) {
    // The CRM address is built into the app and never shown.
    val fixed = com.salespipeline.dialer.BuildConfig.CRM_URL.isNotEmpty()
    var address by rememberSaveable { mutableStateOf(if (fixed) com.salespipeline.dialer.BuildConfig.CRM_URL else startAddress) }
    var email by rememberSaveable { mutableStateOf(startEmail) }
    var password by remember { mutableStateOf("") } // never saved, not even when Android restarts the screen
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var editAddress by rememberSaveable { mutableStateOf(!fixed && startAddress.isEmpty()) }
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

    val act = rememberAct()
    Column(Modifier.fillMaxWidth().padding(top = 56.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Logo(92.dp)
        Text("Sales Pipeline", Modifier.padding(top = 10.dp), fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
        Text("Sign in with your CRM login", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    (error ?: message)?.let { Banner(if (error != null) "Could not sign in" else "Signed out", it, if (error != null) Tone.BAD else Tone.INFO) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (editAddress) OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), label = { Text("CRM address") }, placeholder = { Text("https://") }, singleLine = true, shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next))
        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Username }, label = { Text("Email or username") }, singleLine = true, shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next))
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Password }, label = { Text("Password") }, singleLine = true, shape = RoundedCornerShape(14.dp),
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { TextButton({ show = !show }) { Text(if (show) "Hide" else "Show") } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { go() }))
    }
    MainButton(if (busy) "Signing in…" else "Sign in", enabled = ready) { go() }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Column {
        TextButton({
            if (email.isBlank()) act.say("Type your email first") else act.run("If this login exists, a reset link was sent by email to the admin", { forgot(address, email) })
        }, Modifier.heightIn(min = 48.dp), enabled = !act.busy) { Text("Forgot password?") }
        if (!editAddress && !fixed) TextButton({ editAddress = true }, Modifier.heightIn(min = 48.dp)) { Text("Change CRM address") }
        TextButton(onCheck, Modifier.heightIn(min = 48.dp)) { Text("Check call recording on this phone") }
    }
}
