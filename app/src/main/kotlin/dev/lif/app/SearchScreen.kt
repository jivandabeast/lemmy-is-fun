package dev.lif.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.LemmyV3Client
import dev.lif.lemmy.PostSort
import dev.lif.lemmy.PostView
import dev.lif.lemmy.address
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SearchViewModel(private val app: LifApp, session: Session, private val community: String?) : ViewModel() {
    private val api = session.api
    var query by mutableStateOf("")
    var sort by mutableStateOf(PostSort.TopAll); private set
    var results by mutableStateOf(emptyList<PostView>()); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var finished by mutableStateOf(false); private set
    private var searched = ""
    private var page = 0
    private var job: Job? = null
    val started get() = searched.isNotEmpty()

    fun submit() {
        if (query.isBlank()) return
        searched = query.trim()
        page = 0
        results = emptyList()
        finished = false
        loadNext()
    }

    fun changeSort(new: PostSort) {
        sort = new
        if (started) submit()
    }

    fun loadNext() {
        job?.cancel()
        loading = true
        error = null
        job = viewModelScope.launch {
            try {
                val showNsfw = app.settings.settings.first().showNsfw
                val found = api.searchPosts(searched, community, sort, page + 1)
                page++
                results = (results + found.filter { showNsfw || !it.post.nsfw }).distinctBy { it.post.id }
                finished = found.size < LemmyV3Client.PAGE_SIZE
            } catch (e: LemmyException) {
                error = e.message
            }
            loading = false
        }
    }
}

private val searchSorts = listOf(PostSort.Hot, PostSort.New, PostSort.MostComments, PostSort.Controversial) +
    PostSort.entries.filter { it.isTop }

@Composable
fun SearchScreen(app: LifApp, route: SearchRoute, nav: NavController) {
    val actions = LocalActions.current
    val model = viewModel { SearchViewModel(app, actions.session, route.community) }
    val visited by app.settings.visitedPosts.collectAsStateWithLifecycle(emptySet())
    val opener = LocalLinkOpener.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var expanded by remember { mutableStateOf<Long?>(null) }
    var sorting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!model.started) focus.requestFocus() }

    Scaffold(topBar = { AppBar("Search posts", route.community ?: "all communities", onNav = { nav.popBackStack() }) }) { padding ->
        Column(Modifier.padding(padding)) {
            OutlinedTextField(
                model.query, { model.query = it },
                Modifier.fillMaxWidth().padding(12.dp, 8.dp).focusRequester(focus),
                label = { Text("Search terms") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); model.submit() }),
            )
            Box {
                TextButton({ sorting = true }) {
                    Text("sort: ${if (model.sort.isTop) "top, " else ""}${model.sort.label} ▾")
                }
                Menu(sorting, { sorting = false }) {
                    searchSorts.forEach { sort ->
                        DropdownMenuItem(
                            { Text((if (sort.isTop) "top, " else "") + sort.label) },
                            { sorting = false; model.changeSort(sort) },
                        )
                    }
                }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(model.results, key = { it.post.id }) { view ->
                    val id = view.post.id
                    fun visit() { scope.launch { app.settings.markVisited(view.post.apId) } }
                    PostItem(
                        view, view.post.apId in visited, expanded == id, showCommunity = route.community == null,
                        onOpen = { visit(); nav.navigate(ThreadRoute(id)) },
                        onOpenLink = { visit(); actions.visited(view); view.post.url?.let { opener(it, view.post.urlContentType) } },
                        onToggleActions = { expanded = if (expanded == id) null else id },
                        onCommunity = { nav.navigate(FeedRoute(community = view.community.address)) },
                    )
                }
                if (model.started) item(key = if (model.results.isEmpty()) "empty" else "end") {
                    LoadState(model.loading, model.error, if (model.finished) "No more results" else null, model::loadNext)
                    if (!model.loading && model.error == null && !model.finished) {
                        TextButton(model::loadNext, Modifier.fillMaxWidth()) { Text("Load more") }
                    }
                }
            }
        }
    }
}
