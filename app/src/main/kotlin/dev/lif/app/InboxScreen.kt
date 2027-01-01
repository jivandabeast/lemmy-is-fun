package dev.lif.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.lif.lemmy.InboxFilter
import dev.lif.lemmy.InboxItem
import dev.lif.lemmy.InboxPager
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.address
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class InboxViewModel(private val session: Session, unread: Boolean) : ViewModel() {
    var filter by mutableStateOf(if (unread) InboxFilter.Unread else InboxFilter.All); private set
    var items by mutableStateOf(emptyList<InboxItem>()); private set
    var loading by mutableStateOf(true); private set
    var refreshing by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var atEnd by mutableStateOf(false); private set
    var selected by mutableStateOf<String?>(null)
    /** Goes up each time the list starts over, which takes the reader to the top. */
    var generation by mutableIntStateOf(0); private set
    private var pager = newPager()
    private var job: Job? = null

    init { load(replace = true) }

    private fun newPager() = InboxPager(session.api, filter, session.account?.personId ?: 0)

    fun show(new: InboxFilter) {
        filter = new
        items = emptyList()
        restart()
    }

    fun refresh() {
        refreshing = true
        restart()
    }

    private fun restart() {
        pager = newPager()
        atEnd = false
        load(replace = true)
        session.checkUnread(now = true)
    }

    fun loadMore() {
        if (!loading && !atEnd && error == null) load()
    }

    fun load(replace: Boolean = false) {
        job?.cancel()
        loading = true
        error = null
        val source = pager
        job = viewModelScope.launch {
            try {
                var next = source.next()
                while (next.isEmpty() && !source.atEnd) next = source.next()
                next.forEach { if (it is InboxItem.OnComment) session.comments.update(it.view, always = false) }
                items = ((if (replace) emptyList() else items) + next).distinctBy { it.key }
                atEnd = source.atEnd
                if (replace) {
                    generation++
                    if (filter == InboxFilter.All || filter == InboxFilter.Unread) session.sawMail(next)
                }
            } catch (e: LemmyException) {
                if (e.isLoginRefused) session.expired = true
                error = e.message
            }
            loading = false
            refreshing = false
        }
    }

    fun setRead(item: InboxItem, read: Boolean) = replace(item, read)

    fun withRead(item: InboxItem, read: Boolean): InboxItem = when (item) {
        is InboxItem.Message -> item.copy(read = read)
        is InboxItem.OnComment -> item.copy(read = read)
    }

    private fun replace(item: InboxItem, read: Boolean) {
        items = items.map { if (it.key == item.key) withRead(it, read) else it }
    }

    fun allRead() {
        items = items.map { withRead(it, true) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(nav: NavController, unread: Boolean) {
    val actions = LocalActions.current
    val session = actions.session
    val model = viewModel { InboxViewModel(session, unread) }
    val list = rememberLazyListState()
    var filtering by remember { mutableStateOf(false) }

    fun mark(item: InboxItem, read: Boolean) {
        model.setRead(item, read)
        actions.asUser("read your inbox") {
            try {
                session.api.markRead(item, read)
            } catch (e: LemmyException) {
                model.setRead(item, !read)
                throw e
            }
            session.checkUnread(now = true)
        }
    }

    Scaffold(
        topBar = {
            AppBar("Inbox", session.account?.address, onNav = { nav.popBackStack() }) {
                Box {
                    CompactButton("${model.filter.label} ▾") { filtering = true }
                    Menu(filtering, { filtering = false }) {
                        InboxFilter.entries.forEach {
                            DropdownMenuItem({ Text(it.label) }, { filtering = false; model.show(it) })
                        }
                    }
                }
                CompactButton("mark all read", enabled = session.unread > 0) {
                    actions.asUser("read your inbox") {
                        session.api.markAllRead()
                        model.allRead()
                        session.checkUnread(now = true)
                    }
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(model.refreshing, model::refresh, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), list) {
                items(model.items, key = { it.key }) { item ->
                    val creator = when (item) {
                        is InboxItem.OnComment -> item.view.creator.id
                        is InboxItem.Message -> item.view.creator.id
                    }
                    if (creator !in session.blockedPeople) InboxRow(
                        item, model.selected == item.key, nav,
                        onClick = {
                            model.selected = if (model.selected == item.key) null else item.key
                            if (!item.read && !session.isMe(creator)) mark(item, true)
                        },
                        onUnread = { mark(item, false); model.selected = null },
                    )
                }
                item(key = "end") {
                    LoadState(
                        model.loading && !model.refreshing, model.error,
                        if (model.atEnd && model.items.isEmpty()) "Nothing here" else null,
                        { model.load(replace = model.items.isEmpty()) },
                    )
                }
            }
        }
    }
    LaunchedEffect(model) { session.checkUnread(now = true) }
    // A lazy list holds its place when items appear above, here above the loading row, so go to the top explicitly.
    var shownGeneration by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(model.generation) {
        if (model.generation != shownGeneration) list.scrollToItem(0)
        shownGeneration = model.generation
    }
    LaunchedEffect(list, model) {
        snapshotFlow {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= model.items.size - 6 && model.items.isNotEmpty() && !model.loading
        }.collect { near -> if (near) model.loadMore() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InboxRow(item: InboxItem, selected: Boolean, nav: NavController, onClick: () -> Unit, onUnread: () -> Unit) {
    val actions = LocalActions.current
    val colors = LocalListColors.current
    val small = MaterialTheme.typography.bodySmall
    val sent = item is InboxItem.Message && actions.session.isMe(item.view.creator.id)
    val tint = if (item.read || sent) MaterialTheme.colorScheme.onSurfaceVariant else colors.unread
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().background(if (selected) colors.selected else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics { if (!item.read && !sent) contentDescription = "Unread" },
    ) {
        Column(Modifier.padding(10.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            when (item) {
                is InboxItem.OnComment -> {
                    val view = actions.session.comments.current(item.view)
                    Text(
                        item.view.post?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = small, fontWeight = FontWeight.Bold,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val what = when {
                            item.mention -> "mentioned you"
                            view.comment.parentId == null -> "replied to your post"
                            else -> "replied to you"
                        }
                        Text(view.creator.address, color = tint, style = small, fontWeight = FontWeight.Bold)
                        Text(what, color = tint, style = small)
                        Text(item.view.community?.address.orEmpty(), color = tint, style = small)
                        Text(plural(view.counts.score, "point"), color = tint, style = small)
                        Text(shortAge(item.published), color = tint, style = small)
                    }
                    Markdown(view.comment.content)
                    if (selected) Row {
                        val postId = item.view.post?.id ?: 0
                        VoteButtons(view.myVote) { actions.vote(view, it) }
                        CompactButton("context") { nav.navigate(threadAt(postId, view.comment, above = 3)) }
                        MoreButton { pick ->
                            DropdownMenuItem({ Text("View all comments") }, pick { nav.navigate(ThreadRoute(postId)) })
                            CommentMoreItems(view, pick)
                        }
                        CompactButton("mark unread", onClick = onUnread)
                        CompactButton("reply") { actions.reply(view, postId, item.view.post?.locked == true) }
                    }
                }
                is InboxItem.Message -> {
                    val message = item.view.privateMessage
                    val other = if (sent) item.view.recipient else item.view.creator
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            (if (sent) "to " else "message from ") + other.address,
                            color = tint, style = small, fontWeight = FontWeight.Bold,
                        )
                        Text(shortAge(item.published), color = tint, style = small)
                    }
                    if (message.deleted) Text("deleted", style = small) else Markdown(message.content)
                    if (selected) Row {
                        MoreButton { pick ->
                            DropdownMenuItem({ Text("View ${other.address}") }, pick { actions.onProfile(other) })
                            DropdownMenuItem({ Text("Copy text") }, pick { context.copyText(message.content) })
                            if (!sent) DropdownMenuItem({ Text("Block ${other.address}") }, pick { actions.block(other) })
                        }
                        if (!sent) CompactButton("mark unread", onClick = onUnread)
                        CompactButton(if (sent) "write again" else "reply") { actions.message(other, message.content.takeIf { !sent }) }
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
