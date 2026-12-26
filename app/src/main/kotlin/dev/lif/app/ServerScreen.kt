package dev.lif.app

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.LemmyV3Client
import kotlinx.coroutines.launch

/** Large servers that let anyone read them, checked in December 2026. */
val popularServers = listOf(
    "lemmy.world", "lemmy.ml", "sh.itjust.works", "lemmy.zip", "programming.dev", "lemmy.ca", "feddit.org",
    "lemmy.dbzer0.com", "lemmy.blahaj.zone", "feddit.uk", "beehaw.org", "slrpnk.net", "discuss.tchncs.de", "infosec.pub",
)

@Composable
fun ServerScreen(app: LifApp, known: List<String>, onBack: () -> Unit, onChosen: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val first = known.isEmpty()
    var text by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    fun check(input: String) {
        if (checking) return
        val host = LemmyV3Client.parseHost(input, allowLocal = BuildConfig.DEBUG)
        if (host == null) {
            error = "Enter an address like lemmy.world"
            return
        }
        text = host
        if (host in known) {
            error = "$host is already in your list"
            return
        }
        error = null
        checking = true
        scope.launch {
            try {
                LemmyV3Client.forHost(host, app.http).site()
                onChosen(host)
            } catch (e: LemmyException) {
                error = e.message
            }
            checking = false
        }
    }

    Scaffold(topBar = { AppBar(if (first) "Choose a server" else "Add a server", onNav = if (first) null else onBack) }) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Any Lemmy server works, and each one shows posts from the others too. " +
                    if (first) "You can add more in Settings." else "Pick which one to browse in Settings.",
            )
            OutlinedTextField(
                text, { text = it; error = null }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Server address") }, isError = error != null,
                supportingText = error?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { check(text) }),
            )
            Button({ check(text) }, enabled = !checking) { Text(if (checking) "Checking…" else if (first) "Browse" else "Add") }
            Text("Suggestions", style = MaterialTheme.typography.titleSmall)
            (popularServers.take(7) - known.toSet()).forEach { host ->
                Text(host, Modifier.fillMaxWidth().clickable(enabled = !checking) { check(host) }.padding(vertical = 10.dp))
            }
        }
    }
}
