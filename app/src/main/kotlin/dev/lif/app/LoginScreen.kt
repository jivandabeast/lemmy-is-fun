package dev.lif.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.LemmyV3Client
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(app: LifApp, host: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var server by rememberSaveable { mutableStateOf(host) }
    var name by rememberSaveable { mutableStateOf("") }
    // Not saved with the screen's state, which Android may write to disk.
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var needsCode by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val ready = name.isNotBlank() && password.isNotEmpty() && (!needsCode || code.isNotBlank()) && !busy

    fun login() {
        if (!ready) return
        val address = LemmyV3Client.parseHost(server, allowLocal = BuildConfig.DEBUG)
        if (address == null) {
            error = "Enter a server address like lemmy.world"
            return
        }
        busy = true
        error = null
        scope.launch {
            try {
                val token = LemmyV3Client.forHost(address, app.http).login(name.trim(), password, code.trim().ifEmpty { null })
                val me = LemmyV3Client.forHost(address, app.http, token).site().myUser
                    ?: throw LemmyException("$address didn't accept the login it just gave")
                val view = me.localUserView
                // This restarts navigation, so nothing after it matters.
                app.use(Account(address, view.person.name, view.person.id, token, view.localUser.defaultListingType))
            } catch (e: LemmyException) {
                if (e.code == "missing_totp_token") needsCode = true
                error = loginError(e)
            }
            busy = false
        }
    }

    Scaffold(topBar = { AppBar("Log in", onNav = onBack) }) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                server, { server = it }, Modifier.fillMaxWidth(), label = { Text("Server") }, singleLine = true,
                supportingText = { Text("The server your account is on") },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Username },
                label = { Text("Username or email") }, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
                label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password, imeAction = if (needsCode) ImeAction.Next else ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { login() }),
            )
            if (needsCode) OutlinedTextField(
                code, { code = it }, Modifier.fillMaxWidth().semantics { contentType = ContentType.SmsOtpCode },
                label = { Text("Two-factor code") }, singleLine = true,
                supportingText = { Text("From your authenticator app") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { login() }),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(::login, enabled = ready) { Text(if (busy) "Logging in…" else "Log in") }
            Text(
                "Your password goes only to this server and isn't stored.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun loginError(e: LemmyException) = when (e.code) {
    "incorrect_login" -> "Wrong username or password"
    "missing_totp_token" -> "This account also needs a two-factor code"
    "incorrect_totp_token" -> "That two-factor code didn't work"
    "email_not_verified" -> "Confirm your email address first"
    "registration_application_is_pending" -> "The server hasn't approved this account yet"
    else -> e.message
}
