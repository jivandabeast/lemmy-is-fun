package dev.lif.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.lif.lemmy.CommentRow
import dev.lif.lemmy.CommentSort
import dev.lif.lemmy.CommentTree
import dev.lif.lemmy.CommentView
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.PostView
import dev.lif.lemmy.address
import dev.lif.lemmy.childOf
import dev.lif.lemmy.nextFrom
import dev.lif.lemmy.parentOf
import dev.lif.lemmy.previousFrom
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ThreadViewModel(private val app: LifApp, val session: Session, private val route: ThreadRoute) : ViewModel() {
    private val api = session.api
    private var loaded by mutableStateOf(emptyList<CommentView>())
    private val tree by derivedStateOf {
        val known = loaded.mapTo(HashSet()) { it.comment.id }
        // New comments go first among their siblings. Ones that answer something not shown here stay out.
        val fresh = session.written.filter { written ->
            val comment = written.comment
            comment.id !in known && written.post?.id == route.postId &&
                (if (comment.parentId == null) route.commentId == 0L else comment.path.split('.').any { it.toLong() in known })
        }
        CommentTree((fresh + loaded).filter { it.creator.id !in session.blockedPeople })
    }
    private var collapsed by mutableStateOf(emptySet<Long>())
    val rows by derivedStateOf { tree.rows(collapsed) }
    var post by mutableStateOf<PostView?>(null); private set
    var sort by mutableStateOf(CommentSort.Hot); private set
    var loading by mutableStateOf(true); private set
    var refreshing by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var selected by mutableStateOf(route.selectId.takeIf { it != 0L })
    private var job: Job? = null

    init {
        viewModelScope.launch {
            sort = app.settings.settings.first().commentSort
            load()
        }
    }

    fun load() {
        job?.cancel()
        loading = true
        error = null
        job = viewModelScope.launch {
            try {
                coroutineScope {
                    val comments = async { api.comments(route.postId, route.commentId.takeIf { it != 0L }, sort) }
                    post = api.post(route.postId).also { session.posts.update(it) }
                    loaded = comments.await().onEach { session.comments.update(it, always = false) }
                }
            } catch (e: LemmyException) {
                if (e.isLoginRefused) session.expired = true
                error = e.message
            }
            loading = false
            refreshing = false
        }
    }

    fun refresh() {
        refreshing = true
        load()
    }

    fun changeSort(new: CommentSort) {
        sort = new
        loaded = emptyList()
        load()
        viewModelScope.launch { app.settings.update { it.copy(commentSort = new) } }
    }

    fun toggleCollapsed(id: Long) {
        collapsed = if (id in collapsed) collapsed - id else collapsed + id
        if (selected == id) selected = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadScreen(app: LifApp, route: ThreadRoute, nav: NavController) {
    val actions = LocalActions.current
    val session = actions.session
    val model = viewModel { ThreadViewModel(app, session, route) }
    val post = model.post?.let(session.posts::current)
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val rows = model.rows
    val single = route.commentId != 0L

    fun jump(index: Int?) {
        val item = index?.let { rows[it] } as? CommentRow.Item ?: return
        model.selected = item.view.comment.id
        scope.launch { list.animateScrollToItem(index + 1) } // The post is item 0.
    }

    Scaffold(
        topBar = {
            AppBar(
                post?.post?.name ?: "Comments", post?.community?.address,
                onNav = { nav.popBackStack() },
            ) {
                GlyphButton("✎", "New comment", enabled = post != null) { post?.let(actions::reply) }
                GlyphButton("↻", "Refresh comments") { model.refresh() }
            }
        },
    ) { padding ->
        PullToRefreshBox(model.refreshing, model::refresh, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), list) {
                item(key = "post") {
                    post?.let { view ->
                        PostHeader(view, onCommunity = { nav.navigate(FeedRoute(community = view.community.address)) })
                        CommentsBar(model.sort, model::changeSort, onFull = if (single) {
                            { nav.navigate(ThreadRoute(route.postId)) }
                        } else null)
                    }
                }
                itemsIndexed(rows, key = { _, row ->
                    when (row) {
                        is CommentRow.Item -> row.view.comment.id
                        is CommentRow.Continue -> "more-${row.parentId}"
                    }
                }) { index, row ->
                    when (row) {
                        is CommentRow.Continue -> Indented(row.depth, Modifier.clickable {
                            nav.navigate(ThreadRoute(route.postId, row.parentId))
                        }) {
                            Text(
                                "${plural(row.count.toLong(), "more reply", "more replies")} →",
                                Modifier.padding(vertical = 8.dp),
                                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        is CommentRow.Item -> {
                            val id = row.view.comment.id
                            CommentItem(
                                row,
                                byAuthor = row.view.creator.id == post?.creator?.id,
                                onReply = { actions.reply(it, route.postId, post?.post?.locked == true) },
                                selected = model.selected == id,
                                onClick = {
                                    if (row.collapsed) model.toggleCollapsed(id)
                                    else model.selected = if (model.selected == id) null else id
                                },
                                onPermalink = { nav.navigate(ThreadRoute(route.postId, id)) },
                            ) {
                                CompactButton("done") { model.selected = null }
                                CompactButton("hide") { model.toggleCollapsed(id) }
                                CompactButton("▲ prev", enabled = rows.previousFrom(index) != null) { jump(rows.previousFrom(index)) }
                                CompactButton("next ▼", enabled = rows.nextFrom(index) != null) { jump(rows.nextFrom(index)) }
                                CompactButton("▲ parent", enabled = rows.parentOf(index) != null) { jump(rows.parentOf(index)) }
                                CompactButton("child ▼", enabled = rows.childOf(index) != null) { jump(rows.childOf(index)) }
                            }
                        }
                    }
                }
                item(key = "end") {
                    LoadState(
                        model.loading && !model.refreshing, model.error,
                        if (rows.isEmpty()) "No comments yet" else null, model::load,
                    )
                }
            }
        }
    }
}

@Composable
private fun PostHeader(view: PostView, onCommunity: () -> Unit) {
    val opener = LocalLinkOpener.current
    val post = view.post
    var showBody by rememberSaveable { mutableStateOf(true) }
    val openLink = { post.url?.let { opener(it, post.urlContentType) }; Unit }
    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // As in RIF, the title opens the menu and the thumbnail opens the link.
            Score(view)
            Box(Modifier.weight(1f)) {
                MenuButton({ open ->
                    Column(
                        Modifier.fillMaxWidth().clickable(onClickLabel = "More actions", onClick = open),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(post.name, style = MaterialTheme.typography.titleMedium, color = LocalListColors.current.title)
                        PostDetails(view, showCommunity = true)
                    }
                }) { pick -> MoreItems(view, onCommunity, pick, inComments = true) }
            }
            if (post.url != null) Thumbnail(view, openLink)
        }
        val body = post.body
        if (!body.isNullOrBlank()) {
            Column(Modifier.fillMaxWidth().background(LocalListColors.current.panel).padding(10.dp)) {
                if (showBody) Markdown(body)
                Text(
                    if (showBody) "▴ collapse" else "▾ show text",
                    Modifier.align(Alignment.End).clickable { showBody = !showBody }.padding(4.dp),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        PostActions(view, onOpen = null, onCommunity = onCommunity)
    }
}

@Composable
private fun CommentsBar(sort: CommentSort, onSort: (CommentSort) -> Unit, onFull: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box {
            CompactButton("sort: ${sort.name.lowercase()} ▾") { open = true }
            Menu(open, { open = false }) {
                CommentSort.entries.forEach {
                    DropdownMenuItem({ Text(it.name.lowercase()) }, { open = false; onSort(it) })
                }
            }
        }
        if (onFull != null) CompactButton("▲ full thread", onClick = onFull)
    }
}

/** Indents a row and draws a guide line for each level above it. */
@Composable
private fun Indented(depth: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val guide = LocalListColors.current.guide
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().drawBehind {
                repeat(depth) { level ->
                    val x = (level * INDENT + 6).dp.toPx()
                    drawLine(guide, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx())
                }
            }.padding(start = (depth * INDENT + 8).dp, end = 8.dp),
        ) { content() }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

private const val INDENT = 10

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommentItem(
    row: CommentRow.Item,
    byAuthor: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onPermalink: () -> Unit,
    onReply: (CommentView) -> Unit,
    navigation: @Composable () -> Unit,
) {
    val colors = LocalListColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    val actions = LocalActions.current
    val view = actions.session.comments.current(row.view)
    val comment = view.comment
    var showSource by remember { mutableStateOf(false) }
    if (showSource) SourceDialog(comment.content) { showSource = false }
    val gone = when { comment.deleted -> "deleted by author"; comment.removed -> "removed by a moderator"; else -> null }

    Indented(row.depth, Modifier.background(if (selected) colors.selected else Color.Transparent).clickable(onClick = onClick)) {
        Column(Modifier.padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (selected) FlowRow { navigation() }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(view.creator.address, color = colors.author, style = small, fontWeight = FontWeight.Bold)
                if (byAuthor) Text("OP", color = colors.author, style = small, fontWeight = FontWeight.Bold)
                if (view.creatorIsAdmin) Text("admin", color = colors.admin, style = small)
                else if (view.creatorIsModerator) Text("mod", color = colors.moderator, style = small)
                if (view.creator.botAccount) Text("bot", color = muted, style = small)
                Text(
                    plural(view.counts.score, "point"), style = small,
                    color = when (view.myVote) { 1 -> colors.upvoted; -1 -> colors.downvoted; else -> muted },
                )
                if (view.saved) Text("saved", color = colors.pinned, style = small)
                Text(shortAge(comment.published) + if (comment.updated != null) " (edited)" else "", color = muted, style = small)
                row.hiddenReplies?.let { Text("[+$it]", style = small, fontWeight = FontWeight.Bold) }
            }
            if (!row.collapsed) {
                if (gone != null) Text(gone, color = muted, fontStyle = FontStyle.Italic, style = small)
                else Markdown(comment.content)
            }
            if (selected) FlowRow {
                VoteButtons(view.myVote) { actions.vote(view, it) }
                MoreButton { pick ->
                    CommentMoreItems(view, pick)
                    if (gone == null) DropdownMenuItem({ Text("View source") }, pick { showSource = true })
                }
                CompactButton("permalink", onClick = onPermalink)
                if (gone == null) CompactButton("reply") { onReply(view) }
            }
        }
    }
}

/** What the "⋯" menu of a comment holds, wherever the comment is shown. */
@Composable
fun CommentMoreItems(view: CommentView, pick: (() -> Unit) -> (() -> Unit)) {
    val actions = LocalActions.current
    val context = LocalContext.current
    val comment = view.comment
    val mine = actions.session.isMe(view.creator.id)
    val gone = comment.deleted || comment.removed
    @Composable fun item(label: String, action: () -> Unit) = DropdownMenuItem({ Text(label) }, pick(action))
    item(if (view.saved) "Unsave" else "Save") { actions.save(view) }
    if (mine && !gone) {
        item("Edit") { actions.edit(view) }
        item("Delete") { actions.delete(view) }
    }
    if (mine && comment.deleted) item("Restore") { actions.setDeleted(view, false) }
    item("View ${view.creator.address}") { actions.onProfile(view.creator) }
    if (!gone) item("Copy text") { context.copyText(comment.content) }
    item("Share") { context.shareText(comment.apId) }
    item("Open in browser") { context.openInBrowser(comment.apId) }
    if (!mine && actions.loggedIn) {
        item("Report") { actions.report(view) }
        item("Block ${view.creator.address}") { actions.block(view.creator) }
    }
}

/** The unformatted text, which can be selected to copy part of it. */
@Composable
private fun SourceDialog(text: String, onClose: () -> Unit) = AlertDialog(
    onClose,
    modifier = Modifier.outlined(),
    confirmButton = { TextButton(onClose) { Text("Close") } },
    text = { SelectionContainer(Modifier.verticalScroll(rememberScrollState())) { Text(text) } },
)
