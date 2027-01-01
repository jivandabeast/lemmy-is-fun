package dev.lif.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.lif.lemmy.PostView
import dev.lif.lemmy.address
import dev.lif.lemmy.hostOf

/** One post in a list, as a dense row or a card. */
@Composable
fun PostItem(
    view: PostView,
    visited: Boolean,
    expanded: Boolean,
    showCommunity: Boolean,
    onOpen: () -> Unit,
    onOpenLink: () -> Unit,
    onToggleActions: () -> Unit,
    onCommunity: () -> Unit,
) {
    val current = LocalActions.current.session.posts.current(view)
    if (LocalSettings.current.cards) PostCard(current, visited, showCommunity, onOpen, onOpenLink, onCommunity)
    else PostRow(current, visited, expanded, showCommunity, onOpen, onOpenLink, onToggleActions, onCommunity)
}

/** Tapping the thumbnail opens the link. Tapping elsewhere follows the user's setting, and a long-press shows the actions. */
@Composable
private fun PostRow(
    view: PostView,
    visited: Boolean,
    expanded: Boolean,
    showCommunity: Boolean,
    onOpen: () -> Unit,
    onOpenLink: () -> Unit,
    onToggleActions: () -> Unit,
    onCommunity: () -> Unit,
) {
    val colors = LocalListColors.current
    val post = view.post
    val pinned = post.featuredCommunity || post.featuredLocal
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (expanded) colors.selected else Color.Transparent)
            .combinedClickable(onLongClickLabel = "Show actions", onLongClick = onToggleActions,
                onClick = if (LocalSettings.current.postTap == PostTap.Actions) onToggleActions else onOpen,
            ),
    ) {
        Row(Modifier.padding(vertical = 6.dp, horizontal = 4.dp)) {
            Score(view)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    post.name,
                    color = when { visited -> colors.visited; pinned -> colors.pinned; else -> colors.title },
                    fontWeight = if (pinned) FontWeight.Bold else FontWeight.Medium,
                    style = MaterialTheme.typography.bodyMedium,
                )
                PostDetails(view, showCommunity)
            }
            Thumbnail(view, onClick = if (post.url != null) onOpenLink else onOpen)
        }
        if (expanded) PostActions(view, onOpen, onCommunity)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** The arrows with the score between them. */
@Composable
fun Score(view: PostView) {
    val actions = LocalActions.current
    val colors = LocalListColors.current
    Column(Modifier.width(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        VoteArrow(1, view.myVote, Modifier.fillMaxWidth().height(28.dp)) { actions.vote(view, it) }
        Text(
            shortCount(view.counts.score), Modifier.semantics { contentDescription = "Score ${view.counts.score}" },
            color = when (view.myVote) { 1 -> colors.upvoted; -1 -> colors.downvoted; else -> MaterialTheme.colorScheme.onSurface },
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1,
        )
        if (actions.session.downvotes) VoteArrow(-1, view.myVote, Modifier.fillMaxWidth().height(28.dp)) { actions.vote(view, it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostDetails(view: PostView, showCommunity: Boolean) {
    val colors = LocalListColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (view.post.nsfw) Text("nsfw", color = colors.nsfw, style = small, fontWeight = FontWeight.Bold)
        if (view.post.locked) Text("locked", color = colors.pinned, style = small)
        Text(plural(view.counts.comments, "comment"), style = small, fontWeight = FontWeight.Medium)
        if (showCommunity) Text(view.community.address, color = muted, style = small)
        Text(shortAge(view.post.published), color = muted, style = small)
        Text(
            view.creator.address, style = small,
            color = when { view.creatorIsAdmin -> colors.admin; view.creatorIsModerator -> colors.moderator; else -> muted },
        )
        view.post.url?.let { Text("(${hostOf(it).removePrefix("www.")})", color = muted, style = small) }
    }
}

@Composable
fun Thumbnail(view: PostView, onClick: () -> Unit) {
    val post = view.post
    val label = if (post.url != null) "Open link" else "Open comments"
    Box(
        Modifier.size(64.dp).background(LocalListColors.current.panel)
            .clickable(onClickLabel = label, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val image = view.imageUrl
        when {
            view.hidesPicture -> Text("nsfw", color = LocalListColors.current.nsfw, style = MaterialTheme.typography.labelMedium)
            image != null -> AsyncImage(
                model = sizedImage(image, 192), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
            else -> Text(
                if (post.url != null) "link" else "text",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/** Posts marked NSFW can still turn up in profiles and saved posts when the user has them off. */
val PostView.hidesPicture: Boolean
    @Composable get() = post.nsfw && !LocalSettings.current.showNsfw

val PostView.imageUrl: String?
    get() = post.thumbnailUrl ?: post.url?.takeIf { post.urlContentType?.startsWith("image/") == true }

/** Lemmy's image host can resize, which saves a lot of data in lists. */
fun sizedImage(url: String, pixels: Int) =
    if ("/pictrs/image/" in url && '?' !in url) "$url?thumbnail=$pixels&format=webp" else url

/** Actions under a post. [onOpen] is null in the comments, where hiding makes no sense either. */
@Composable
fun PostActions(view: PostView, onOpen: (() -> Unit)?, onCommunity: () -> Unit) {
    val actions = LocalActions.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        ShareMenu(view) { open -> CompactButton("share", onClick = open) }
        CompactButton(if (view.saved) "unsave" else "save") { actions.save(view) }
        if (onOpen != null) CompactButton("hide") { actions.hide(view, true) }
        MoreButton { pick -> MoreItems(view, onCommunity, pick, inComments = onOpen == null) }
        if (onOpen != null) CompactButton("comments", onClick = onOpen)
    }
}

@Composable
fun ShareMenu(view: PostView, button: @Composable (open: () -> Unit) -> Unit) = MenuButton(button) { pick ->
    val context = LocalContext.current
    view.post.url?.let { url ->
        DropdownMenuItem({ Text("Share link") }, pick { context.shareText(url) })
        DropdownMenuItem({ Text("Copy link") }, pick { context.copyText(url) })
    }
    DropdownMenuItem({ Text("Share post") }, pick { context.shareText(view.post.apId) })
    DropdownMenuItem({ Text("Copy post address") }, pick { context.copyText(view.post.apId) })
}

/** What the "⋯" menu of a post holds. The comments screen adds replying and editing. */
@Composable
fun MoreItems(view: PostView, onCommunity: () -> Unit, pick: (() -> Unit) -> (() -> Unit), inComments: Boolean = false) {
    val context = LocalContext.current
    val actions = LocalActions.current
    val mine = actions.session.isMe(view.creator.id)
    @Composable fun item(label: String, action: () -> Unit) = DropdownMenuItem({ Text(label) }, pick(action))
    if (inComments) item("Reply") { actions.reply(view) }
    if (inComments && mine) item("Edit") { actions.edit(view) }
    item("View ${view.community.address}", onCommunity)
    item("View ${view.creator.address}") { actions.onProfile(view.creator) }
    view.post.url?.let { url -> item("Open link in browser") { context.openInBrowser(url) } }
    item("Open comments in browser") { context.openInBrowser(view.post.apId) }
    if (!view.post.deleted) item("Crosspost") { actions.crosspost(view) }
    item("Filter posts like this") { actions.ask = Ask.Filter(view) }
    if (mine) {
        if (view.post.deleted) item("Restore") { actions.setDeleted(view, false) } else item("Delete") { actions.delete(view) }
    } else if (actions.loggedIn) {
        item("Report") { actions.report(view) }
        item("Block ${view.creator.address}") { actions.block(view.creator) }
        item("Block ${view.community.address}") { actions.block(view.community) }
    }
}
