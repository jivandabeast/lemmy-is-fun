package dev.lif.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.lif.lemmy.PostView

/** Large layout: title, then the picture or the first lines of text. Tapping the picture opens the link. */
@Composable
fun PostCard(
    view: PostView,
    visited: Boolean,
    showCommunity: Boolean,
    onOpen: () -> Unit,
    onOpenLink: () -> Unit,
    onCommunity: () -> Unit,
) {
    val colors = LocalListColors.current
    val actions = LocalActions.current
    val post = view.post
    val pinned = post.featuredCommunity || post.featuredLocal
    val lines = LocalSettings.current.cardTextLines
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Column(Modifier.padding(12.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    post.name,
                    color = when { visited -> colors.visited; pinned -> colors.pinned; else -> colors.title },
                    fontWeight = if (pinned) FontWeight.Bold else FontWeight.Medium,
                    style = MaterialTheme.typography.titleMedium,
                )
                PostDetails(view, showCommunity)
            }
            if (view.imageUrl != null) CardImage(view, if (post.url != null) onOpenLink else onOpen)
            val body = post.body
            if (!body.isNullOrBlank() && lines > 0) CardText(body, lines)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    VoteArrow(1, view.myVote, Modifier.size(36.dp)) { actions.vote(view, it) }
                    Text(
                        shortCount(view.counts.score),
                        Modifier.semantics { contentDescription = "Score ${view.counts.score}" },
                        style = MaterialTheme.typography.labelLarge,
                        color = when (view.myVote) { 1 -> colors.upvoted; -1 -> colors.downvoted; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                    )
                    if (actions.session.downvotes) VoteArrow(-1, view.myVote, Modifier.size(36.dp)) { actions.vote(view, it) }
                }
                Row {
                    CompactButton(if (view.saved) "unsave" else "save") { actions.save(view) }
                    ShareMenu(view) { open -> CompactButton("share", onClick = open) }
                    MoreButton { pick ->
                        // The buttons don't all fit on a phone, so hiding moves in here.
                        DropdownMenuItem({ Text("Hide") }, pick { actions.hide(view, true) })
                        MoreItems(view, onCommunity, pick)
                    }
                    CompactButton("comments", onClick = onOpen)
                }
            }
        }
    }
}

private val learnedRatios = mutableStateMapOf<String, Float>()

@Composable
private fun CardImage(view: PostView, onClick: () -> Unit) {
    val url = view.imageUrl.orEmpty()
    // Knowing the shape in advance stops the list from jumping as pictures arrive. Some servers don't send it,
    // so it is learned from the picture and kept for scrolling back. Very tall ones are cropped.
    val known = view.imageDetails?.takeIf { it.width > 0 && it.height > 0 }?.let { it.width.toFloat() / it.height }
    val hidden = view.hidesPicture
    val ratio = if (hidden) 16f / 9 else (known ?: learnedRatios[url] ?: (16f / 9)).coerceIn(0.45f, 4f)
    val label = if (view.post.url != null) "Open link" else "Open comments"
    Box(
        Modifier.fillMaxWidth().aspectRatio(ratio).background(LocalListColors.current.panel)
            .clickable(onClickLabel = label, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (hidden) Text("nsfw", color = LocalListColors.current.nsfw)
        else AsyncImage(
            model = sizedImage(url, 1080), contentDescription = null,
            onSuccess = { if (known == null) learnedRatios[url] = it.result.image.run { width.toFloat() / height } },
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun CardText(body: String, lines: Int) {
    val preview = remember(body) { plainText(body) }
    if (preview.isEmpty()) return
    Row(Modifier.padding(12.dp, 8.dp).height(IntrinsicSize.Min)) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(LocalListColors.current.guide))
        Text(
            preview, Modifier.padding(start = 8.dp), maxLines = lines, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
        )
    }
}
