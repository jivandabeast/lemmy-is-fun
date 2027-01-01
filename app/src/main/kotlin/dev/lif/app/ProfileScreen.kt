package dev.lif.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.lif.lemmy.CommentView
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.PersonView
import dev.lif.lemmy.PostSort
import dev.lif.lemmy.ProfileItem
import dev.lif.lemmy.ProfileList
import dev.lif.lemmy.ProfilePager
import dev.lif.lemmy.ProfileSort
import dev.lif.lemmy.address
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class ProfileViewModel(private val session: Session, private val name: String) : ViewModel() {
    var person by mutableStateOf<PersonView?>(null); private set
    var items by mutableStateOf(emptyList<ProfileItem>()); private set
    var list by mutableStateOf(ProfileList.Overview); private set
    var sort by mutableStateOf(ProfileSort.New); private set
    var loading by mutableStateOf(true); private set
    var refreshing by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var atEnd by mutableStateOf(false); private set
    var selected by mutableStateOf<String?>(null)
    private var pager = newPager()
    private var job: Job? = null

    init { load() }

    private fun newPager() = ProfilePager(session.api, name, list, sort)

    fun show(newList: ProfileList = list, newSort: ProfileSort = sort) {
        list = newList
        sort = newSort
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
                if (person == null || replace) person = session.api.person(name, PostSort.New, 1, savedOnly = false).personView
                var next = source.next()
                while (next.isEmpty() && !source.atEnd) next = source.next()
                next.forEach {
                    when (it) {
                        is ProfileItem.OnPost -> session.posts.update(it.view, always = false)
                        is ProfileItem.OnComment -> session.comments.update(it.view, always = false)
                    }
                }
                items = ((if (replace) emptyList() else items) + next).distinctBy { it.key }
                atEnd = source.atEnd
            } catch (e: LemmyException) {
                if (e.isLoginRefused) session.expired = true
                error = if (e.code == "couldnt_find_person") "${session.host} doesn't know $name" else e.message
            }
            loading = false
            refreshing = false
        }
    }
}

/** What someone wrote and, on the user's own profile, what they saved and voted on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(app: LifApp, route: ProfileRoute, nav: NavController) {
    val actions = LocalActions.current
    val session = actions.session
    val context = LocalContext.current
    val opener = LocalLinkOpener.current
    val scope = rememberCoroutineScope()
    val model = viewModel { ProfileViewModel(session, route.name) }
    val visited by app.settings.visitedPosts.collectAsStateWithLifecycle(emptySet())
    val list = rememberLazyListState()
    val person = model.person?.person
    val mine = person != null && session.isMe(person.id)
    val tabs = ProfileList.entries.filter { mine || !it.own }

    Scaffold(
        topBar = {
            Column {
                AppBar(person?.address ?: route.name, session.host, onNav = { nav.popBackStack() }) {
                    MenuButton({ open -> CompactButton("${model.sort.label} ▾", onClick = open) }) { pick ->
                        ProfileSort.entries.forEach { DropdownMenuItem({ Text(it.label) }, pick { model.show(newSort = it) }) }
                    }
                    if (person != null) MenuButton({ open -> GlyphButton("⋮", "More", onClick = open) }) { pick ->
                        DropdownMenuItem({ Text("Refresh") }, pick(model::refresh))
                        if (mine) DropdownMenuItem({ Text("Inbox") }, pick { nav.navigate(InboxRoute()) })
                        else DropdownMenuItem({ Text("Send a message") }, pick { actions.message(person, null) })
                        DropdownMenuItem({ Text("Share") }, pick { context.shareText(person.actorId) })
                        DropdownMenuItem({ Text("Open in browser") }, pick { context.openInBrowser(person.actorId) })
                        if (!mine && actions.loggedIn) {
                            val blocked = person.id in session.blockedPeople
                            DropdownMenuItem({ Text(if (blocked) "Unblock" else "Block") }, pick {
                                if (blocked) actions.unblock(person) else actions.block(person)
                            })
                        }
                    }
                }
                SecondaryScrollableTabRow(
                    tabs.indexOf(model.list).coerceAtLeast(0), edgePadding = 0.dp,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    tabs.forEach { tab -> Tab(tab == model.list, { if (tab != model.list) model.show(tab) }, text = { Text(tab.label) }) }
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(model.refreshing, model::refresh, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), list) {
                model.person?.let { view -> item(key = "about") { About(view) } }
                items(model.items, key = { it.key }) { item ->
                    val toggle = { model.selected = if (model.selected == item.key) null else item.key }
                    when (item) {
                        is ProfileItem.OnPost -> {
                            val view = item.view
                            fun visit() { scope.launch { app.settings.markVisited(view.post.apId) } }
                            PostItem(
                                view, view.post.apId in visited, model.selected == item.key, showCommunity = true,
                                onOpen = { visit(); nav.navigate(ThreadRoute(view.post.id)) },
                                onOpenLink = { visit(); actions.visited(view); view.post.url?.let { opener(it, view.post.urlContentType) } },
                                onToggleActions = toggle,
                                onCommunity = { nav.navigate(FeedRoute(community = view.community.address)) },
                            )
                        }
                        is ProfileItem.OnComment -> ProfileComment(item.view, model.selected == item.key, nav, toggle)
                    }
                }
                item(key = "end") {
                    val message = if (!model.atEnd) null else if (model.items.isEmpty()) "Nothing here" else "End of list"
                    LoadState(model.loading && !model.refreshing, model.error, message, model::load)
                }
            }
        }
    }
    LaunchedEffect(list, model) {
        snapshotFlow {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= list.layoutInfo.totalItemsCount - 8 && model.items.isNotEmpty() && !model.loading
        }.collect { near -> if (near) model.loadMore() }
    }
}

@Composable
private fun About(view: PersonView) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(12.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        view.person.displayName?.takeIf { it != view.person.name }?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        Text(
            listOfNotNull(
                plural(view.counts.postCount, "post"), plural(view.counts.commentCount, "comment"),
                "joined ${shortAge(view.person.published)} ago", "admin".takeIf { view.isAdmin }, "bot".takeIf { view.person.botAccount },
            ).joinToString(" · "),
            color = muted, style = MaterialTheme.typography.bodySmall,
        )
        view.person.bio?.takeIf { it.isNotBlank() }?.let { Markdown(it) }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileComment(raw: CommentView, selected: Boolean, nav: NavController, onClick: () -> Unit) {
    val actions = LocalActions.current
    val colors = LocalListColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    val view = actions.session.comments.current(raw)
    val post = raw.post
    Column(Modifier.fillMaxWidth().background(if (selected) colors.selected else Color.Transparent).clickable(onClick = onClick)) {
        Column(Modifier.padding(10.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(post?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = small, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(view.creator.address, color = colors.author, style = small, fontWeight = FontWeight.Bold)
                Text(raw.community?.address.orEmpty(), color = muted, style = small)
                Text(
                    plural(view.counts.score, "point"), style = small,
                    color = when (view.myVote) { 1 -> colors.upvoted; -1 -> colors.downvoted; else -> muted },
                )
                Text(shortAge(view.comment.published), color = muted, style = small)
            }
            if (view.comment.deleted || view.comment.removed) Text("deleted", color = muted, style = small)
            else Markdown(view.comment.content)
            if (selected && post != null) FlowRow {
                VoteButtons(view.myVote) { actions.vote(view, it) }
                CompactButton("context") { nav.navigate(threadAt(post.id, view.comment, above = 3)) }
                MoreButton { pick ->
                    DropdownMenuItem({ Text("View all comments") }, pick { nav.navigate(ThreadRoute(post.id)) })
                    CommentMoreItems(view, pick)
                }
                CompactButton("reply") { actions.reply(view, post.id, post.locked) }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
