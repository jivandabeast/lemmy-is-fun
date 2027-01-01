package dev.lif.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.lif.lemmy.CommunityView
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.Listing
import dev.lif.lemmy.PostSort
import dev.lif.lemmy.PostView
import dev.lif.lemmy.address
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Web address of a community written as `name@server`. */
fun communityPage(name: String) = "https://${name.substringAfter('@')}/c/${name.substringBefore('@')}"

class FeedViewModel(private val app: LifApp, private val session: Session, private val route: FeedRoute) : ViewModel() {
    private val api = session.api
    var posts by mutableStateOf(emptyList<PostView>()); private set
    var sort by mutableStateOf(PostSort.Active); private set
    var loading by mutableStateOf(true); private set
    var refreshing by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var atEnd by mutableStateOf(false); private set
    /** Goes up each time the list is replaced rather than extended. */
    var generation by mutableIntStateOf(0); private set
    private var cursor: String? = null
    private var showNsfw = false
    private var job: Job? = null

    private val owner = session.account?.address ?: session.host
    private val isMain = route.community == null && !route.saved
    /** Where to scroll to after bringing back a saved feed: the post at the top and how far it had scrolled. */
    var place: Pair<Long, Int>? = null

    /** True while the user's server is still fetching the posts of a community it didn't know. */
    var fetching by mutableStateOf(false); private set
    val isRemote = route.community?.contains('@') == true
    /** The server answered, but doesn't have this community. */
    var unknown by mutableStateOf(false); private set

    init {
        viewModelScope.launch {
            val settings = app.settings.settings.first()
            sort = settings.postSort
            showNsfw = settings.showNsfw
            if (restore()) loading = false else load(fromStart = true)
            app.settings.settings.map { it.showNsfw }.distinctUntilChanged().drop(1).collect {
                showNsfw = it
                posts = emptyList()
                load(fromStart = true)
            }
        }
    }

    private fun restore(): Boolean {
        val saved = app.feeds.saved?.takeIf {
            isMain && it.owner == owner && it.listing == route.listing && it.sort == sort && it.showNsfw == showNsfw && it.posts.isNotEmpty()
        } ?: return false
        posts = saved.posts
        cursor = saved.cursor
        atEnd = saved.atEnd
        place = saved.topPost to saved.offset
        generation++
        session.checkUnread()
        return true
    }

    /** Remembers the feed and the reader's place in it for the next launch. */
    fun keep(topPost: Long, offset: Int) {
        if (!isMain || posts.isEmpty()) return
        val kept = posts.map(session.posts::current).trimmedAround(topPost)
        app.feeds.save(SavedFeed(owner, route.listing, sort, showNsfw, kept, cursor, atEnd, topPost, offset))
    }

    fun changeSort(new: PostSort) {
        sort = new
        posts = emptyList()
        load(fromStart = true)
        viewModelScope.launch { app.settings.update { it.copy(postSort = new) } }
    }

    fun refresh() {
        refreshing = true
        load(fromStart = true)
    }

    fun loadMore() {
        if (!loading && !atEnd && error == null) load(fromStart = false)
    }

    fun retry() = load(fromStart = posts.isEmpty())

    private fun load(fromStart: Boolean) {
        job?.cancel()
        loading = true
        fetching = false
        unknown = false
        error = null
        job = viewModelScope.launch {
            try {
                suspend fun page() = api.posts(
                    Listing.valueOf(route.listing), route.community, sort, if (fromStart) null else cursor, showNsfw, route.saved,
                )
                var page = page()
                if (fromStart && isRemote && page.posts.isEmpty() && session.account != null) {
                    // A server answers as soon as it knows a community, and fetches its posts after that.
                    fetching = true
                    for (seconds in listOf(2, 4, 6, 10)) {
                        delay(seconds * 1000L)
                        page = page()
                        if (page.posts.isNotEmpty()) break
                    }
                }
                val fresh = page.posts.filter { showNsfw || !it.post.nsfw }
                fresh.forEach { session.posts.update(it, always = false) }
                if (fromStart) session.lastHidden = null
                session.checkUnread()
                posts = ((if (fromStart) emptyList() else posts) + fresh).distinctBy { it.post.id }
                cursor = page.nextPage
                if (fromStart) generation++
                atEnd = page.nextPage == null || page.posts.isEmpty()
            } catch (e: LemmyException) {
                if (e.isLoginRefused) session.expired = true
                unknown = isRemote && !e.isLoginRefused && e.code != null && e.code != "rate_limit_error"
                error = when {
                    !unknown -> e.message
                    session.account != null -> "${session.host} couldn't fetch ${route.community}"
                    else -> "${session.host} doesn't have ${route.community} yet. Log in to have it fetched"
                }
            }
            fetching = false
            // Not reached when cancelled, so a newer load keeps its own state.
            loading = false
            refreshing = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(app: LifApp, route: FeedRoute, nav: NavController) {
    val actions = LocalActions.current
    val session = actions.session
    val preview = actions.preview
    val host = session.host
    val model = viewModel { FeedViewModel(app, session, route) }
    // Reads the current state of each post, so hiding, deleting and blocking take rows away at once.
    val settings = LocalSettings.current
    val filters = if (settings.filtersOn && !route.saved) settings.filters else emptyList()
    val shown = model.posts.filter { raw ->
        val view = session.posts.current(raw)
        session.shows(view) && !view.hidden && filters.none { it.hides(view, inCommunity = route.community != null) }
    }
    // A filter that matches nearly everything would otherwise load page after page without showing anything.
    val unseen = model.posts.size - 1 - (shown.lastOrNull()?.let { last -> model.posts.indexOfLast { it.post.id == last.post.id } } ?: -1)
    var patience by remember { mutableIntStateOf(PATIENCE) }
    val paused by rememberUpdatedState(unseen >= patience)
    val visited by app.settings.visitedPosts.collectAsStateWithLifecycle(emptySet())
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val list = rememberLazyListState()
    val opener = LocalLinkOpener.current
    val context = LocalContext.current
    var expanded by remember { mutableStateOf<Long?>(null) }
    var menu by remember { mutableStateOf(false) }
    var sidebar by remember { mutableStateOf(false) }

    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }

    ModalNavigationDrawer(
        gesturesEnabled = preview == null,
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainer) {
                if (preview == null) CommunityDrawer(onDiscover = {
                    scope.launch { drawer.close() }
                    nav.navigate(DiscoverRoute)
                }) { target ->
                    scope.launch { drawer.close() }
                    app.feeds.forget()
                    if (target != route) nav.navigate(target) {
                        if (target.community == null && !target.saved) popUpTo(0) { inclusive = true }
                    }
                }
            }
        },
    ) {
        Scaffold(
            topBar = {
                Column {
                    AppBar(
                        title = route.community ?: if (route.saved) "Saved" else route.listing,
                        subtitle = if (preview == null) host else "$host · as a guest",
                        navGlyph = if (preview == null) "☰" else "←", navLabel = if (preview == null) "Communities" else "Back",
                        onNav = {
                            when {
                                preview == null -> scope.launch { drawer.open() }
                                nav.previousBackStackEntry == null -> preview.onClose()
                                else -> nav.popBackStack()
                            }
                        },
                    ) {
                        if (preview != null) route.community?.let { name -> SubscribeButton(preview.home, actions.nameAtHome(name)) }
                        if (session.unread > 0) CompactButton("✉\uFE0E ${session.unread}") { nav.navigate(InboxRoute()) }
                        GlyphButton("⌕", "Search posts") { nav.navigate(SearchRoute(route.community)) }
                        Box {
                            GlyphButton("⋮", "More") { menu = true }
                            Menu(menu, { menu = false }) {
                                fun pick(action: () -> Unit) = { menu = false; action() }
                                DropdownMenuItem({ Text("Refresh") }, pick(model::refresh))
                                DropdownMenuItem({ Text("Sidebar") }, pick { sidebar = true })
                                if (preview != null) {
                                    route.community?.let { name ->
                                        DropdownMenuItem({ Text("Open on ${preview.home.session.host}") }, pick { preview.onOpenAtHome(actions.nameAtHome(name)) })
                                        DropdownMenuItem({ Text("Open in browser") }, pick { context.openInBrowser(communityPage(if ('@' in name) name else "$name@$host")) })
                                    }
                                    return@Menu
                                }
                                if (actions.loggedIn) DropdownMenuItem({ Text("New post") }, pick { actions.newPost(route.community) })
                                if (route.community != null) shown.firstOrNull()?.community?.let { community ->
                                    val on = actions.isSubscribed(community.address)
                                    DropdownMenuItem({ Text(if (on) "Unsubscribe" else "Subscribe") }, pick { actions.subscribe(community, !on) })
                                }
                                if (actions.loggedIn) {
                                    DropdownMenuItem({ Text("Profile") }, pick { session.account?.let { nav.navigate(ProfileRoute(it.name)) } })
                                    val mail = if (session.unread > 0) "Inbox (${session.unread})" else "Inbox"
                                    DropdownMenuItem({ Text(mail) }, pick { nav.navigate(InboxRoute()) })
                                    DropdownMenuItem({ Text("Saved posts") }, pick { nav.navigate(FeedRoute(saved = true)) })
                                } else DropdownMenuItem({ Text("Log in") }, pick(actions.onLogin))
                                DropdownMenuItem({ Text("Settings") }, pick { nav.navigate(SettingsRoute) })
                                DropdownMenuItem({ Text("Accounts") }, pick { nav.navigate(AccountsRoute) })
                                session.account?.let {
                                    DropdownMenuItem({ Text("Log out: ${it.name}") }, pick {
                                        app.browseAsGuest() // The account stays in the list, so coming back needs no password.
                                        app.toast("Now browsing as a guest")
                                    })
                                }
                            }
                        }
                    }
                    SortTabs(model.sort) {
                        if (it != model.sort) model.changeSort(it) else {
                            scope.launch { list.scrollToItem(0) }
                            model.refresh()
                        }
                    }
                }
            },
            bottomBar = { UndoHide(actions) },
        ) { padding ->
            PullToRefreshBox(model.refreshing, model::refresh, Modifier.padding(padding).fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), list) {
                    items(shown, key = { it.post.id }) { view ->
                        val id = view.post.id
                        fun visit() { scope.launch { app.settings.markVisited(view.post.apId) } }
                        PostItem(
                            view,
                            visited = view.read || view.post.apId in visited,
                            expanded = expanded == id,
                            showCommunity = route.community == null,
                            onOpen = { visit(); nav.navigate(ThreadRoute(id)) },
                            onOpenLink = { visit(); actions.visited(view); view.post.url?.let { opener(it, view.post.urlContentType) } },
                            onToggleActions = { expanded = if (expanded == id) null else id },
                            onCommunity = { nav.navigate(FeedRoute(community = view.community.address)) },
                        )
                    }
                    item(key = "end") {
                        val message = if (!model.atEnd) null else if (shown.isEmpty()) "No posts here" else "End of list"
                        LoadState(model.loading && !model.refreshing, model.error, message, model::retry) {
                            if (model.unknown) route.community?.let { name ->
                                CompactButton("open in browser") { context.openInBrowser(communityPage(name)) }
                            }
                        }
                        if (paused && !model.loading && !model.atEnd && model.error == null) Column(
                            Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("The last $unseen posts are hidden", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            CompactButton("keep looking") { patience = unseen + PATIENCE; model.loadMore() }
                        }
                        if (model.fetching) Text(
                            "$host is fetching this community. The first posts can take a few seconds.",
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp), textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    // A lazy list holds its place when items appear above, so go to the top of a new list explicitly.
    // Remembering the last one handled keeps the position when coming back from another screen.
    var shownGeneration by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(model.generation) {
        if (model.generation != shownGeneration) {
            val place = model.place
            model.place = null
            val index = shown.indexOfFirst { it.post.id == place?.first }
            if (place != null && index >= 0) list.scrollToItem(index, place.second) else list.scrollToItem(0)
            shownGeneration = model.generation
        }
    }
    val keep = {
        // Before the list is measured there is nothing worth remembering.
        if (list.layoutInfo.totalItemsCount > 1) shown.getOrNull(list.firstVisibleItemIndex)?.let { model.keep(it.post.id, list.firstVisibleItemScrollOffset) }
    }
    val currentKeep by rememberUpdatedState(keep)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { currentKeep() }
    DisposableEffect(Unit) { onDispose { currentKeep() } }
    LaunchedEffect(list, model) {
        snapshotFlow {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            // Reading the size re-checks after each page, in case one page doesn't fill the screen.
            last >= list.layoutInfo.totalItemsCount - 9 && model.posts.isNotEmpty() && !model.loading && !paused
        }.collect { near -> if (near) model.loadMore() }
    }
    if (sidebar) SidebarSheet(route.community) { sidebar = false }
}

/** Offers to bring back the post just hidden. Stays until something else replaces it, as in RIF. */
@Composable
private fun UndoHide(actions: Actions) {
    val hidden = actions.session.lastHidden ?: return
    Row(
        Modifier.fillMaxWidth().background(LocalListColors.current.panel).navigationBarsPadding().padding(16.dp, 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Post hidden", Modifier.weight(1f))
        CompactButton("undo") { actions.hide(hidden, false) }
        CompactButton("✕", Modifier.semantics { contentDescription = "Dismiss" }) { actions.session.lastHidden = null }
    }
}

/** How many hidden posts in a row to load before asking whether to go on. */
private const val PATIENCE = 150

private val sortTabs = listOf(
    PostSort.Active, PostSort.Hot, PostSort.New, PostSort.Scaled, PostSort.TopDay, PostSort.Controversial,
    PostSort.MostComments, PostSort.NewComments, PostSort.Old,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortTabs(current: PostSort, onPick: (PostSort) -> Unit) {
    var choosingTop by remember { mutableStateOf(false) }
    val selected = sortTabs.indexOfFirst { it == current || (it.isTop && current.isTop) }.coerceAtLeast(0)
    SecondaryScrollableTabRow(
        selected, edgePadding = 0.dp, containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        sortTabs.forEachIndexed { i, sort ->
            Tab(
                selected = i == selected,
                onClick = { if (sort.isTop) choosingTop = true else onPick(sort) },
                text = {
                    if (sort.isTop) Box {
                        Text(if (current.isTop) "top: ${current.label}" else "top")
                        Menu(choosingTop, { choosingTop = false }) {
                            PostSort.entries.filter { it.isTop }.forEach {
                                DropdownMenuItem({ Text(it.label) }, { choosingTop = false; onPick(it) })
                            }
                        }
                    } else Text(sort.label)
                },
            )
        }
    }
}

class CommunityListModel(session: Session) : ViewModel() {
    private val api = session.api
    var query by mutableStateOf(""); private set
    var results by mutableStateOf(emptyList<CommunityView>()); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var popular = emptyList<CommunityView>()
    private var job: Job? = null

    init { search("") }

    fun search(text: String) {
        query = text
        val term = text.trim()
        // Show local matches at once, then ask the server.
        results = popular.filter { it.community.name.contains(term, true) || it.community.title.contains(term, true) }
        job?.cancel()
        error = null
        loading = false
        if (term.isEmpty() && popular.isNotEmpty()) return
        job = viewModelScope.launch {
            if (term.isNotEmpty()) delay(350)
            loading = true
            try {
                if (term.isEmpty()) {
                    popular = api.popularCommunities(showNsfw = false)
                    results = popular
                } else {
                    results = (results + api.searchCommunities(term)).distinctBy { it.community.id }
                }
            } catch (e: LemmyException) {
                error = e.message
            }
            loading = false
        }
    }
}

@Composable
private fun CommunityDrawer(onDiscover: () -> Unit, onOpen: (FeedRoute) -> Unit) {
    val actions = LocalActions.current
    val session = actions.session
    val model = viewModel(key = "communities") { CommunityListModel(session) }
    val term = model.query.trim()
    val mine = session.subscriptions.filter { it.name.contains(term, true) || it.title.contains(term, true) }
    val mineIds = mine.map { it.id }.toSet()
    // Takes the focus the drawer hands out on opening, so the keyboard stays closed until asked for.
    Column(Modifier.focusable()) {
        OutlinedTextField(
            model.query, model::search, Modifier.fillMaxWidth().padding(12.dp),
            label = { Text("Go to community") }, singleLine = true,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = {
                model.query.filterNot { it.isWhitespace() }.removePrefix("!").removePrefix("/c/").takeIf { it.isNotEmpty() }
                    ?.let { onOpen(FeedRoute(community = it)) }
            }),
        )
        LazyColumn {
            if (model.query.isBlank()) {
                items(Listing.entries.filter { actions.loggedIn || it != Listing.Subscribed }.sortedByDescending { it == Listing.Subscribed }) { listing ->
                    Text(
                        when (listing) {
                            Listing.All -> "All servers"
                            Listing.Local -> "Local to ${session.host}"
                            Listing.Subscribed -> "Subscribed"
                        },
                        Modifier.fillMaxWidth().clickable { onOpen(FeedRoute(listing.name)) }.padding(16.dp, 12.dp),
                        fontWeight = FontWeight.Bold,
                    )
                }
                item {
                    Text(
                        "Discover communities", Modifier.fillMaxWidth().clickable(onClick = onDiscover).padding(16.dp, 12.dp),
                        color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
                    )
                    HorizontalDivider()
                }
            }
            items(mine, key = { "mine-${it.id}" }) { community ->
                Text(
                    community.address,
                    Modifier.fillMaxWidth().clickable { onOpen(FeedRoute(community = community.address)) }.padding(16.dp, 10.dp),
                )
            }
            if (mine.isNotEmpty()) item { HorizontalDivider() }
            items(model.results.filter { it.community.id !in mineIds }, key = { it.community.id }) { item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.weight(1f)
                        .clickable { onOpen(FeedRoute(community = item.community.address)) }
                        .padding(16.dp, 8.dp),
                ) {
                    Text(item.community.address)
                    Text(
                        plural(item.counts.subscribers, "subscriber"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (actions.loggedIn) CompactButton("subscribe") { actions.subscribe(item.community, true) }
                }
            }
            item {
                val empty = if (model.results.isEmpty() && mine.isEmpty()) "No communities found" else null
                LoadState(model.loading, model.error, empty, onRetry = { model.search(model.query) })
            }
        }
    }
}
