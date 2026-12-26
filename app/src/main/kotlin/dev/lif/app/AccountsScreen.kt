package dev.lif.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun AccountsScreen(app: LifApp, actions: Actions, onBack: () -> Unit) {
    val accounts by app.accounts.accounts.collectAsStateWithLifecycle(emptyList())
    val session = actions.session
    Scaffold(topBar = { AppBar("Accounts", onNav = onBack) }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            accounts.forEach { account ->
                val current = account.address == session.account?.address
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Choice(account.address, current, Modifier.weight(1f)) {
                        if (!current) actions.ask = Ask.Confirm("Switch to ${account.address}?", "Switch") { app.switchTo(account) }
                    }
                    CompactButton("remove") {
                        actions.ask = Ask.Confirm("Remove ${account.address}? You'll need its password to add it again.", "Remove") {
                            app.remove(account)
                        }
                    }
                }
            }
            Choice("Guest on ${session.host}", session.account == null) { if (actions.loggedIn) app.browseAsGuest() }
            Text(
                "+ Add an account", Modifier.fillMaxWidth().clickable(onClick = actions.onLogin).padding(16.dp, 12.dp),
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
