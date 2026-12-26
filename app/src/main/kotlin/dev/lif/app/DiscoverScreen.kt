package dev.lif.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.lif.lemmy.CommunityPager
import dev.lif.lemmy.CommunitySort
import dev.lif.lemmy.FoundCommunity
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.LemmyV3Client
import dev.lif.lemmy.communityNameOn
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Communities that live on the user's servers and on the popular ones they switched on. */
class DiscoverViewModel(private val app: LifApp, private val session: Session) : ViewModel() {
    var servers by mutableStateOf(emptyList<String>()); private set
    var sort by mutableStateOf(CommunitySort.Active); private set
    var items by mutableStateOf(emptyList<FoundCommunity>()); private set
    var failed by mutableStateOf(emptyMap<String, String>()); private set
    var loading by mutableStateOf(true); private set
    var refreshing by mutableStateOf(false); private set
    var atEnd by mutableStateOf(false); private set
    /** Goes up each time the list is replaced rather than extended. */
    var generation by mutableIntStateOf(0); private set
    private var showNsfw = false
    private var pager: CommunityPager? = null
    private var job: Job? = null

    /** Whether the user's server has a community yet, by address. */
    private val atHome = mutableStateMapOf<String, Boolean>()
    private val checks = Semaphore(3)
    // Asked without the login, because a server fetches what it doesn't know for its own users.
    private val guest = LemmyV3Client.forHost(session.host, app.http)

    init {
        viewModelScope.launch {
            app.settings.settings.map { (it.servers + it.discoverServers).distinct() to it.showNsfw }.distinctUntilChanged().collect { (hosts, nsfw) ->
                servers = hosts
                showNsfw = nsfw
                restart()
            }
        }
    }

    fun changeSort(new: CommunitySort) {
        if (new == sort) return
        sort = new
        restart()
    }

    fun refresh() {
        refreshing = true
        start()
    }

    fun restart() {
        items = emptyList()
        start()
    }

    private fun start() {
        pager = CommunityPager(servers.associateWith { LemmyV3Client.forHost(it, app.http) }, sort, showNsfw)
        load(fromStart = true)
    }

    fun loadMore() { if (!loading && !atEnd) load(fromStart = false) }

    private fun load(fromStart: Boolean) {
        val pager = pager ?: return
        job?.cancel()
        loading = true
        job = viewModelScope.launch {
            val next = pager.next().filter { showNsfw || !it.view.community.nsfw }
            // A community can move to a later page while reading, and then it comes twice.
            items = ((if (fromStart) emptyList() else items) + next).distinctBy { it.address }
            failed = pager.failed.toMap()
            atEnd = pager.atEnd
            if (fromStart) generation++
            loading = false
            refreshing = false
        }
    }

    fun isAtHome(item: FoundCommunity) = item.host == session.host || atHome[item.address] == true

    suspend fun check(item: FoundCommunity) {
        if (item.host == session.host || item.address in atHome) return
        delay(400) // Skips rows that are only scrolled past.
        checks.withPermit {
            try {
                guest.community(item.address)
                atHome[item.address] = true
            } catch (e: LemmyException) {
                if (e.isMissing) atHome[item.address] = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(app: LifApp, nav: NavController) {
    val actions = LocalActions.current
    val home = actions.session.host
    val model = viewModel { DiscoverViewModel(app, actions.session) }
    val list = rememberLazyListState()
    var choosing by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            Column {
                AppBar("Discover communities", "on ${plural(model.servers.size.toLong(), "server")}", onNav = { nav.popBackStack() }) {
                    CompactButton("servers ▾") { choosing = true }
                }
                SecondaryTabRow(model.sort.ordinal, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    CommunitySort.entries.forEach { sort ->
                        Tab(sort == model.sort, { model.changeSort(sort) }, text = { Text(sort.label) })
                    }
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(model.refreshing, model::refresh, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), list) {
                if (model.servers.all { it !in popularServers || it == home }) item(key = "hint") {
                    Text(
                        "Add popular servers to find more communities →",
                        Modifier.fillMaxWidth().clickable { choosing = true }.padding(16.dp, 12.dp), color = MaterialTheme.colorScheme.primary,
                    )
                    HorizontalDivider()
                }
                if (model.failed.isNotEmpty()) item(key = "failed") {
                    Column(Modifier.padding(16.dp, 8.dp)) {
                        model.failed.values.forEach { Caption(it) }
                        CompactButton("try again") { model.restart() }
                    }
                    HorizontalDivider()
                }
                items(model.items, key = { it.address }) { item ->
                    LaunchedEffect(item.address) { model.check(item) }
                    CommunityRow(item, atHome = if (model.isAtHome(item)) home else null) {
                        // The user's own server needs no preview.
                        nav.navigate(if (item.host == home) FeedRoute(community = item.view.community.name) else PreviewRoute(item.host, item.view.community.name))
                    }
                }
                item(key = "end") {
                    val message = if (!model.atEnd) null else if (model.items.isEmpty()) "No communities found" else "End of list"
                    LoadState(model.loading && !model.refreshing, null, message, onRetry = {})
                }
            }
        }
    }
    var shownGeneration by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(model.generation) {
        if (model.generation != shownGeneration) list.scrollToItem(0)
        shownGeneration = model.generation
    }
    LaunchedEffect(list, model) {
        snapshotFlow {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= list.layoutInfo.totalItemsCount - 9 && model.items.isNotEmpty() && !model.loading
        }.collect { near -> if (near) model.loadMore() }
    }
    if (choosing) ServersSheet(app) { choosing = false }
}

@Composable
private fun CommunityRow(item: FoundCommunity, atHome: String?, onOpen: () -> Unit) {
    val actions = LocalActions.current
    val community = item.view.community
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    val about = remember(community.description) { community.description?.take(600)?.let(::plainText).orEmpty().replace(Regex("\\s+"), " ") }
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(community.title, fontWeight = FontWeight.Medium, color = LocalListColors.current.title)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.address, color = muted, style = small)
                if (community.nsfw) Text("nsfw", color = LocalListColors.current.nsfw, style = small, fontWeight = FontWeight.Bold)
                if (atHome != null) Text("already on $atHome", color = LocalListColors.current.pinned, style = small)
            }
            Text(
                "${shortCount(item.view.counts.usersActiveMonth)} active this month · ${plural(item.view.counts.subscribers, "subscriber")}",
                style = small,
            )
            if (about.isNotEmpty()) Text(about, color = muted, style = small, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        SubscribeButton(actions, communityNameOn(actions.session.host, community.name, item.host))
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

/** Subscribes with the user's own account, whichever server the community lives on. */
@Composable
fun SubscribeButton(home: Actions, address: String) {
    val on = home.isSubscribed(address)
    val busy = address in home.session.joining
    CompactButton(if (busy) "wait…" else if (on) "unsubscribe" else "subscribe", enabled = !busy) { home.subscribe(address, !on) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServersSheet(app: LifApp, onDismiss: () -> Unit) {
    val settings = LocalSettings.current
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Heading("Your servers")
            Caption("Always included. Change them in Settings.", Modifier.padding(16.dp, 4.dp))
            settings.servers.forEach { Text(it, Modifier.padding(16.dp, 6.dp)) }
            Heading("Popular servers")
            (popularServers - settings.servers.toSet()).forEach { host ->
                Toggle(host, null, host in settings.discoverServers) { on ->
                    scope.launch { app.settings.update { it.copy(discoverServers = if (on) it.discoverServers + host else it.discoverServers - host) } }
                }
            }
        }
    }
}
