package dev.lif.app

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(app: LifApp, settings: Settings, onAddServer: () -> Unit, onFilters: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    fun save(change: (Settings) -> Settings) { scope.launch { app.settings.update(change) } }

    Scaffold(topBar = { AppBar("Settings", onNav = onBack) }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            Heading("Servers")
            settings.servers.forEach { server ->
                val current = server == settings.host
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Choice(server, current, Modifier.weight(1f)) { if (!current) app.switchTo(server) }
                    // The one in use has to stay, so switch away from it first.
                    if (!current) CompactButton("remove") { save { it.copy(servers = it.servers - server) } }
                }
            }
            Text(
                "+ Add a server", Modifier.fillMaxWidth().clickable(onClick = onAddServer).padding(16.dp, 12.dp),
                color = MaterialTheme.colorScheme.primary,
            )
            Heading("Posts")
            Toggle("Cards", "Large pictures and a few lines of text, instead of the compact list", settings.cards) { on ->
                save { it.copy(cards = on) }
            }
            if (settings.cards) CardTextLines(settings.cardTextLines) { lines -> save { it.copy(cardTextLines = lines) } }
            else {
                Caption("Tapping a post", Modifier.padding(16.dp, 4.dp))
                PostTap.entries.forEach { tap -> Choice(tap.label, tap == settings.postTap) { save { it.copy(postTap = tap) } } }
            }
            Heading("Content")
            Toggle("Show NSFW posts", null, settings.showNsfw) { on -> save { it.copy(showNsfw = on) } }
            Column(Modifier.fillMaxWidth().clickable(onClick = onFilters).padding(16.dp, 8.dp)) {
                Text("Post filters")
                val count = plural(settings.filters.size.toLong(), "filter")
                Caption(if (settings.filters.isEmpty()) "Hide posts by title, community or website" else if (settings.filtersOn) count else "$count, turned off")
            }
            Heading("Notifications")
            MailChecks(settings.mailCheck) { choice -> save { it.copy(mailCheck = choice) } }
            Heading("Links")
            Caption("Open web links in", Modifier.padding(16.dp, 4.dp))
            BrowserChoices(settings.browser) { choice -> save { it.copy(browser = choice) } }
            Caption("Communities your server doesn't have yet", Modifier.padding(16.dp, 4.dp))
            UnknownCommunity.entries.forEach { choice ->
                Choice(choice.label, choice == settings.unknownCommunity) { save { it.copy(unknownCommunity = choice) } }
            }
            Heading("Theme")
            ThemeMode.entries.forEach { mode -> Choice(mode.label, mode == settings.theme) { save { it.copy(theme = mode) } } }
            Toggle("Black background", "Makes the whole dark theme black. Saves power on OLED screens", settings.blackBackground) { on ->
                save { it.copy(blackBackground = on) }
            }
            Heading("Text size")
            TextSize.entries.forEach { size -> Choice(size.label, size == settings.textSize) { save { it.copy(textSize = size) } } }
        }
    }
}

@Composable
private fun BrowserChoices(current: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val tabs = remember { context.tabBrowsers() }
    val default = remember { context.defaultBrowserName() }
    Choice("LIF itself", current == IN_APP) { onPick(IN_APP) }
    tabs.forEach { (id, name) -> Choice("A $name tab inside LIF", current == id) { onPick(id) } }
    Choice(if (default == null) "The default browser" else "The default browser, $default", current == DEFAULT_BROWSER) { onPick(DEFAULT_BROWSER) }
}

@Composable
private fun MailChecks(current: MailCheck, onPick: (MailCheck) -> Unit) {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(NotificationManager::class.java) }
    var allowed by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    LifecycleResumeEffect(Unit) {
        allowed = manager.areNotificationsEnabled()
        onPauseOrDispose {}
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = manager.areNotificationsEnabled() }
    Caption("Check the inbox of every account you're logged in to", Modifier.padding(16.dp, 4.dp))
    MailCheck.entries.forEach { choice ->
        Choice(choice.label, choice == current) {
            onPick(choice)
            if (choice != MailCheck.Off && !allowed && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    if (current == MailCheck.Off) return
    if (allowed) Caption("Android may check later than this to save battery", Modifier.padding(16.dp, 4.dp))
    else Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Android is blocking notifications from LIF", Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
        CompactButton("allow") {
            context.startActivity(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, context.packageName))
        }
    }
}

@Composable
fun Heading(text: String) = Text(
    text, Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp),
    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall,
)

@Composable
fun Caption(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

@Composable
fun Toggle(title: String, caption: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(16.dp, 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(title)
        if (caption != null) Caption(caption)
    }
    Switch(on, onCheckedChange = null)
}

@Composable
fun Choice(label: String, selected: Boolean, modifier: Modifier = Modifier, onPick: () -> Unit) = Row(
    modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onPick).padding(16.dp, 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(selected, onClick = null)
    Text(label, Modifier.padding(start = 12.dp))
}

@Composable
private fun CardTextLines(lines: Int, onChange: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text("Text on cards")
        Caption(if (lines == 0) "None" else plural(lines.toLong(), "line"))
    }
    GlyphButton("−", "Fewer lines", enabled = lines > 0) { onChange(lines - 1) }
    GlyphButton("+", "More lines", enabled = lines < 20) { onChange(lines + 1) }
}
