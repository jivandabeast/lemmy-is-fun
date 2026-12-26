package dev.lif.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.lif.lemmy.CommunityView
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.address

private data class SidebarInfo(
    val title: String, val subtitle: String, val body: String, val link: String, val moderators: List<String>,
    val community: CommunityView? = null,
)

/** Details of a community, or of the server when [community] is null. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SidebarSheet(community: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val actions = LocalActions.current
    val api = actions.session.api
    val host = actions.session.host
    var info by remember { mutableStateOf<SidebarInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        error = null
        try {
            info = if (community == null) {
                val response = api.site()
                val site = response.siteView.site
                SidebarInfo(site.name, "Lemmy ${response.version}", site.sidebar ?: site.description.orEmpty(), "https://$host/", emptyList())
            } else {
                val response = api.community(community)
                val found = response.communityView
                SidebarInfo(
                    found.community.title,
                    plural(found.counts.subscribers, "subscriber") + " · " +
                        shortCount(found.counts.usersActiveMonth) + " active this month",
                    found.community.description.orEmpty(), found.community.actorId,
                    response.moderators.map { it.moderator.address }, found,
                )
            }
        } catch (e: LemmyException) {
            error = e.message
        }
    }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val shown = info
        if (shown == null) {
            LoadState(error == null, error, null, onRetry = { attempt++ })
            return@ModalBottomSheet
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(shown.title, style = MaterialTheme.typography.titleLarge)
            Text(shown.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row {
                shown.community?.let { view ->
                    val on = actions.isSubscribed(view.community.address)
                    TextButton({ actions.subscribe(view.community, !on) }) { Text(if (on) "Unsubscribe" else "Subscribe") }
                    if (actions.loggedIn) {
                        val blocked = view.community.id in actions.session.blockedCommunities
                        TextButton({ if (blocked) actions.unblock(view.community) else actions.block(view.community) }) {
                            Text(if (blocked) "Unblock" else "Block")
                        }
                    }
                }
                TextButton({ context.shareText(shown.link) }) { Text("Share") }
                TextButton({ context.copyText(shown.link) }) { Text("Copy link") }
            }
            Markdown(shown.body.ifBlank { "No description." })
            if (shown.moderators.isNotEmpty()) {
                Text("Moderators", style = MaterialTheme.typography.titleSmall)
                shown.moderators.forEach { Text(it) }
            }
        }
    }
}
