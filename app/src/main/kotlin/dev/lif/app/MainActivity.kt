package dev.lif.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.lif.lemmy.Comment
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.LemmyV3Client
import dev.lif.lemmy.LinkTarget
import dev.lif.lemmy.Listing
import dev.lif.lemmy.PostForm
import dev.lif.lemmy.address
import dev.lif.lemmy.resolveLink
import dev.lif.lemmy.sharedPost
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object ServerRoute
@Serializable data class FeedRoute(val listing: String = Listing.All.name, val community: String? = null, val saved: Boolean = false)
/** With a [commentId], shows only that comment and its replies. [selectId] picks out one of them. */
@Serializable data class ThreadRoute(val postId: Long, val commentId: Long = 0, val selectId: Long = commentId)
@Serializable data class SearchRoute(val community: String? = null)
@Serializable data class ImageRoute(val url: String)
@Serializable data class VideoRoute(val url: String)
@Serializable data class BrowserRoute(val url: String)
/** [name] is `name`, or `name@server` for someone from elsewhere. */
@Serializable data class ProfileRoute(val name: String)
@Serializable data object SettingsRoute
@Serializable data object FiltersRoute
@Serializable data object DiscoverRoute
/** The community called [name] on [host], as a guest there. */
@Serializable data class PreviewRoute(val host: String, val name: String)
@Serializable data class LoginRoute(val host: String)
@Serializable data object AccountsRoute
@Serializable data class InboxRoute(val unread: Boolean = false)
/** [kind] is an [EditorKind]. [targetId] is the comment being answered or edited, or who gets the message. */
@Serializable data class EditorRoute(val kind: String, val postId: Long = 0, val targetId: Long = 0, val name: String = "")

/** [kind] is a [PostEditorKind]. [postId] is the post being edited or crossposted. */
@Serializable data class PostEditorRoute(val kind: String, val postId: Long = 0, val shared: Boolean = false)

/** The thread around a comment, starting up to [above] levels higher. */
fun threadAt(postId: Long, comment: Comment, above: Int): ThreadRoute {
    val parents = comment.path.split('.').drop(1).dropLast(1).mapNotNull { it.toLongOrNull() }
    return ThreadRoute(postId, parents.takeLast(above).firstOrNull() ?: comment.id, comment.id)
}

class MainActivity : ComponentActivity() {
    /** Address of the account whose inbox a tapped notification asks for, until it is open. */
    private var inboxOf by mutableStateOf<String?>(null)

    /** What another app shared, until the post editor has it. Waits for the user to log in. */
    private var shared by mutableStateOf<Shared?>(null)

    private class Shared(val post: PostForm, val image: Uri?)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) {
        inboxOf = intent.getStringExtra(INBOX_OF)
        if (intent.action != Intent.ACTION_SEND) return
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        val post = sharedPost(text, intent.getStringExtra(Intent.EXTRA_SUBJECT))
        // Only what another app hands out. A file address could point at LIF's own private files.
        val image = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.takeIf { it.scheme == "content" }
        if (image != null || post != PostForm()) shared = Shared(post, image) else toast("There's nothing in that to post")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Coming back through the recent apps list brings the same intent, which was dealt with before.
        val again = savedInstanceState != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!again) take(intent)
        val app = application as LifApp
        setContent {
            val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val accounts by app.accounts.accounts.collectAsStateWithLifecycle(initialValue = null)
            val feedReady by produceState(app.feeds.saved != null) { if (!value) app.feeds.load(); value = true }
            settings?.let { current ->
                if (!feedReady) return@let
                val known = accounts ?: return@let
                val account = known.firstOrNull { it.address == current.account && it.host == current.host }
                val dark = isDark(current.theme)
                LaunchedEffect(dark) {
                    val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    enableEdgeToEdge(style, style)
                }
                LaunchedEffect(inboxOf) {
                    val wanted = inboxOf ?: return@LaunchedEffect
                    if (wanted == account?.address) return@LaunchedEffect // AppNavigation opens it.
                    val other = known.firstOrNull { it.address == wanted }
                    if (other != null) app.switchTo(other) else inboxOf = null
                }
                LifTheme(current) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        // Ids and names belong to one server, so changing it or the user starts navigation afresh.
                        key(current.host, account?.token) { AppNavigation(app, current, account) }
                    }
                }
            }
        }
    }

    @Composable
    private fun AppNavigation(app: LifApp, settings: Settings, account: Account?) {
        val nav = rememberNavController()
        // Kept from before a change, so screens still fading out don't see the next server.
        val host = remember { settings.host.orEmpty() }
        val actions = remember {
            settings.host?.let {
                Actions(app.session(it, account), app, onLogin = { nav.navigate(LoginRoute(it)) }, onEditor = { route -> nav.navigate(route) },
                    onPostEditor = { route ->
                        // A post left open has its draft, which the new screen asks about. Two at once would overwrite each other's.
                        nav.navigate(route) { if (route.shared) popUpTo<PostEditorRoute> { inclusive = true } }
                    },
                    onProfile = { person -> nav.navigate(ProfileRoute(person.address)) })
            }
        }
        fun openWeb(url: String) = openWeb(url, settings.browser, nav)
        fun openCommunity(name: String) {
            val page = FeedRoute(community = name)
            if (settings.unknownCommunity == UnknownCommunity.Fetch || '@' !in name) return nav.navigate(page)
            lifecycleScope.launch {
                val known = try {
                    // Asked without the login, because a server fetches what it doesn't know for its own users.
                    LemmyV3Client.forHost(host, app.http).community(name)
                    true
                } catch (e: LemmyException) {
                    e.code == null // Not an answer, so let the feed show what's wrong.
                }
                if (known) nav.navigate(page) else openWeb(communityPage(name))
            }
        }
        val openLink = linkOpener(nav, host, settings.browser, ::openCommunity)
        if (actions == null) {
            // Nothing works before there is a server.
            ServerScreen(app, emptyList(), onBack = {}) { added ->
                lifecycleScope.launch { app.settings.update { it.copy(host = added, servers = it.servers + added) } }
            }
            return
        }
        val home = remember {
            val saved = app.feeds.saved?.takeIf { it.owner == (account?.address ?: host) }
            FeedRoute(listing = (Listing.entries.firstOrNull { it.name == (saved?.listing ?: account?.listing) } ?: Listing.All).name)
        }
        CompositionLocalProvider(LocalLinkOpener provides openLink, LocalActions provides actions) {
            NavHost(nav, startDestination = home) {
                composable<ServerRoute> {
                    ServerScreen(app, settings.servers, onBack = { nav.popBackStack() }) { added ->
                        lifecycleScope.launch {
                            app.settings.update { it.copy(servers = it.servers + added) }
                            nav.popBackStack()
                        }
                    }
                }
                composable<LoginRoute> { LoginScreen(app, it.toRoute<LoginRoute>().host) { nav.popBackStack() } }
                composable<AccountsRoute> { AccountsScreen(app, actions) { nav.popBackStack() } }
                composable<InboxRoute> { InboxScreen(nav, it.toRoute<InboxRoute>().unread) }
                composable<EditorRoute> { entry ->
                    // Sending can finish after leaving, when going back again would close the wrong screen.
                    EditorScreen(app, actions.session, settings, entry.toRoute()) {
                        if (nav.currentBackStackEntry?.id == entry.id) nav.popBackStack()
                    }
                }
                composable<PostEditorRoute> { entry ->
                    PostEditorScreen(app, actions.session, settings, entry.toRoute()) { created ->
                        if (nav.currentBackStackEntry?.id != entry.id) return@PostEditorScreen
                        nav.popBackStack()
                        if (created != null) nav.navigate(ThreadRoute(created))
                    }
                }
                browsing(app, nav)
                composable<DiscoverRoute> { DiscoverScreen(app, nav) }
                composable<PreviewRoute> {
                    PreviewScreen(app, it.toRoute(), settings.browser, actions, nav, ::openCommunity)
                }
                composable<SettingsRoute> {
                    SettingsScreen(app, settings, onAddServer = { nav.navigate(ServerRoute) }, onFilters = { nav.navigate(FiltersRoute) }) { nav.popBackStack() }
                }
                composable<FiltersRoute> { FiltersScreen(app, settings) { nav.popBackStack() } }
            }
            LaunchedEffect(inboxOf) {
                if (account == null || inboxOf != account.address) return@LaunchedEffect
                inboxOf = null
                nav.navigate(InboxRoute(unread = true)) { popUpTo<InboxRoute> { inclusive = true } }
            }
            LaunchedEffect(shared) {
                val post = shared ?: return@LaunchedEffect
                if (account != null) shared = null
                actions.newPost(post.post, post.image) // Asks a guest to log in, after which this runs again.
            }
            AskDialog(actions)
            if (actions.session.expired && account != null) Dialog(
                app::browseAsGuest, "Log in", { actions.session.expired = false; actions.onLogin() }, cancel = "Continue as guest",
            ) { Text("Your login for ${account.address} has ended.") }
        }
    }

    private fun openWeb(url: String, browser: String, nav: NavController) = when (browser) {
        IN_APP -> nav.navigate(BrowserRoute(url))
        DEFAULT_BROWSER -> openInBrowser(url)
        else -> openTab(url, browser)
    }

    /** Opens links the way [host] means them. */
    private fun linkOpener(nav: NavController, host: String, browser: String, openCommunity: (String) -> Unit): LinkOpener = { url, type ->
        when (val target = resolveLink(url, host, type)) {
            is LinkTarget.Image -> nav.navigate(ImageRoute(target.url))
            is LinkTarget.Video -> nav.navigate(VideoRoute(target.url))
            is LinkTarget.CommunityPage -> openCommunity(target.name)
            is LinkTarget.PersonPage -> nav.navigate(ProfileRoute(target.name))
            is LinkTarget.PostPage -> nav.navigate(ThreadRoute(target.id))
            is LinkTarget.Web -> openWeb(target.url, browser, nav)
            null -> toast("Can't open this link")
        }
    }

    companion object {
        const val INBOX_OF = "inbox_of"
    }

    /** The screens that work the same on any server, for a user or a guest. */
    private fun NavGraphBuilder.browsing(app: LifApp, nav: NavController) {
        composable<FeedRoute> { FeedScreen(app, it.toRoute(), nav) }
        composable<ThreadRoute> { ThreadScreen(app, it.toRoute(), nav) }
        composable<SearchRoute> { SearchScreen(app, it.toRoute(), nav) }
        composable<ProfileRoute> { ProfileScreen(app, it.toRoute(), nav) }
        composable<BrowserRoute> { BrowserScreen(it.toRoute<BrowserRoute>().url) { nav.popBackStack() } }
        composable<ImageRoute> { ImageScreen(app, it.toRoute<ImageRoute>().url) { nav.popBackStack() } }
        composable<VideoRoute> { VideoScreen(it.toRoute<VideoRoute>().url) { nav.popBackStack() } }
    }

    /** Another server seen as a guest. It has its own navigation, because ids and names there mean something else. */
    @Composable
    private fun PreviewScreen(
        app: LifApp, route: PreviewRoute, browser: String, home: Actions, outer: NavController, openAtHome: (String) -> Unit,
    ) {
        val nav = rememberNavController()
        val session = viewModel { PreviewModel(app, route.host) }.session
        val actions = remember(session) {
            Actions(session, app, onLogin = {}, onEditor = {}, onPostEditor = {}, onProfile = { nav.navigate(ProfileRoute(it.address)) },
                preview = Preview(home, onClose = { outer.popBackStack() }, onOpenAtHome = { outer.navigate(FeedRoute(community = it)) }))
        }
        val openLink = linkOpener(nav, route.host, browser) { name ->
            if ('@' in name) openAtHome(actions.nameAtHome(name)) else nav.navigate(FeedRoute(community = name))
        }
        val start = remember { FeedRoute(community = route.name) }
        CompositionLocalProvider(LocalLinkOpener provides openLink, LocalActions provides actions) {
            NavHost(nav, startDestination = start) { browsing(app, nav) }
            AskDialog(actions)
        }
    }
}

/** Keeps the guest session while the preview is open, also when the screen is rebuilt. */
class PreviewModel(app: LifApp, host: String) : ViewModel() {
    val session = Session(app, host, account = null)
    override fun onCleared() = session.scope.cancel()
}
