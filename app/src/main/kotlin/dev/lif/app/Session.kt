package dev.lif.app

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.lif.lemmy.CommentView
import dev.lif.lemmy.Community
import dev.lif.lemmy.InboxItem
import dev.lif.lemmy.LemmyApi
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.LemmyV3Client
import dev.lif.lemmy.PostForm
import dev.lif.lemmy.PostView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Browsing one server, as a user or as a guest when [account] is null. Lives until either changes. */
class Session(private val app: LifApp, val host: String, val account: Account?) {
    val api: LemmyApi = LemmyV3Client.forHost(host, app.http, account?.token)

    /** For actions that should finish even if the user leaves the screen. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val posts = Changes<PostView> { it.post.id }
    val comments = Changes<CommentView> { it.comment.id }

    /** Comments written in this session, newest first, so open threads can show them without reloading. */
    val written = mutableStateListOf<CommentView>()

    var subscriptions by mutableStateOf(emptyList<Community>()); private set
    /** Communities being joined that the server may still have to fetch, by address. */
    var joining by mutableStateOf(emptySet<String>())
    var downvotes by mutableStateOf(true); private set
    var unread by mutableIntStateOf(0); private set
    var expired by mutableStateOf(false)
    var blockedPeople by mutableStateOf(emptySet<Long>())
    var blockedCommunities by mutableStateOf(emptySet<Long>())
    /** The post the undo bar offers to bring back. */
    var lastHidden by mutableStateOf<PostView?>(null)
    /** What the editor is about to change or answer, handed over when it opens. */
    var editorText: String? = null
    var editorPost: PostForm? = null
    /** A picture another app shared, to upload as the post editor opens. */
    var editorImage: Uri? = null

    private var unreadChecked = 0L

    init { refresh() }

    fun isMe(personId: Long) = account?.personId == personId

    fun shows(view: PostView) = !view.post.deleted && view.creator.id !in blockedPeople && view.community.id !in blockedCommunities

    /** Reads the user's subscriptions and the server's rules again. */
    fun refresh() {
        scope.launch {
            try {
                val site = api.site()
                downvotes = site.siteView.localSite.enableDownvotes
                if (account == null) return@launch
                val me = site.myUser
                if (me == null) {
                    expired = true // The server answers as if to a guest when the token is no longer valid.
                    return@launch
                }
                blockedPeople = me.personBlocks.map { it.target.id }.toSet()
                blockedCommunities = me.communityBlocks.map { it.community.id }.toSet()
                subscriptions = me.follows.map { it.community }.sortedBy { it.name.lowercase() }
                val listing = me.localUserView.localUser.defaultListingType
                if (listing != account.listing) app.accounts.save(account.copy(listing = listing))
            } catch (_: LemmyException) {
                // The list on screen reports connection trouble itself.
            }
        }
    }

    fun setSubscribed(community: Community, on: Boolean) {
        val others = subscriptions.filter { it.id != community.id }
        subscriptions = if (on) (others + community).sortedBy { it.name.lowercase() } else others
    }

    /** The user is looking at [items], the newest in the inbox, so there is no need to notify about them. */
    fun sawMail(items: List<InboxItem>) {
        if (account != null) scope.launch { app.mail.seen(account, items) }
    }

    /** Counts unread mail, at most every five minutes unless [now]. */
    fun checkUnread(now: Boolean = false) {
        if (account == null || (!now && System.currentTimeMillis() - unreadChecked < 5 * 60_000)) return
        unreadChecked = System.currentTimeMillis()
        scope.launch {
            try {
                unread = api.unreadCount().total
            } catch (_: LemmyException) {
                unreadChecked = 0
            }
        }
    }
}
