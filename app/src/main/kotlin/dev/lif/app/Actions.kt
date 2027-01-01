package dev.lif.app

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import dev.lif.lemmy.CommentView
import dev.lif.lemmy.Community
import dev.lif.lemmy.FilterKind
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.Person
import dev.lif.lemmy.PostFilter
import dev.lif.lemmy.PostForm
import dev.lif.lemmy.PostView
import dev.lif.lemmy.address
import dev.lif.lemmy.communityNameOn
import dev.lif.lemmy.crosspost
import dev.lif.lemmy.fullName
import dev.lif.lemmy.hostOf
import dev.lif.lemmy.voted
import kotlinx.coroutines.launch

/** A question shown over the current screen. */
sealed interface Ask {
    data class Login(val reason: String) : Ask
    /** Something a guest preview can't do. */
    data class LeavePreview(val what: String) : Ask
    data class Confirm(val text: String, val button: String, val run: () -> Unit) : Ask
    /** Which posts like [view] to hide from now on. */
    data class Filter(val view: PostView) : Ask
    data class Report(val what: String, val send: suspend (String) -> Unit) : Ask
}

val LocalActions = staticCompositionLocalOf<Actions> { error("No session") }

/** Looking at another server as a guest, while [home] is where the user belongs. */
class Preview(val home: Actions, val onClose: () -> Unit, val onOpenAtHome: (community: String) -> Unit)

/** Everything the user can do to posts and comments. Guests are asked to log in instead. */
class Actions(
    val session: Session,
    private val app: LifApp,
    val onLogin: () -> Unit,
    private val onEditor: (EditorRoute) -> Unit,
    private val onPostEditor: (PostEditorRoute) -> Unit,
    val onProfile: (Person) -> Unit,
    val preview: Preview? = null,
) {
    var ask by mutableStateOf<Ask?>(null)
    val loggedIn get() = session.account != null
    private val api = session.api

    fun vote(view: PostView, direction: Int) = asUser("vote") {
        session.posts.change(view, { it.voted(direction) }) { api.votePost(it.post.id, it.myVote ?: 0) }
    }

    fun vote(view: CommentView, direction: Int) = asUser("vote") {
        session.comments.change(view, { it.voted(direction) }) { api.voteComment(it.comment.id, it.myVote ?: 0).keepingPlace(it) }
    }

    fun save(view: PostView) = asUser("save posts") {
        app.toast(if (view.saved) "Unsaved" else "Saved")
        session.posts.change(view, { it.copy(saved = !it.saved) }) { api.savePost(it.post.id, it.saved) }
    }

    fun save(view: CommentView) = asUser("save comments") {
        app.toast(if (view.saved) "Unsaved" else "Saved")
        session.comments.change(view, { it.copy(saved = !it.saved) }) { api.saveComment(it.comment.id, it.saved).keepingPlace(it) }
    }

    fun hide(view: PostView, hide: Boolean) = asUser("hide posts") {
        session.lastHidden = view.takeIf { hide }
        try {
            session.posts.change(view, { it.copy(hidden = hide) }) { api.hidePost(it.post.id, it.hidden); null }
        } catch (e: LemmyException) {
            if (session.lastHidden?.post?.id == view.post.id) session.lastHidden = null
            throw e
        }
    }

    /** Tells the server a link was opened, so other devices know. Nothing is said if it fails. */
    fun visited(view: PostView) {
        if (!loggedIn || view.read) return
        session.scope.launch {
            try {
                api.markPostRead(view.post.id)
            } catch (_: LemmyException) {
            }
        }
    }

    fun reply(post: PostView) = asUser("comment") {
        if (post.post.locked) return@asUser app.toast("This post is locked")
        session.editorText = post.post.body
        onEditor(EditorRoute(EditorKind.Reply.name, post.post.id, name = post.creator.address))
    }

    fun reply(comment: CommentView, postId: Long, locked: Boolean = false) = asUser("reply") {
        if (locked) return@asUser app.toast("This post is locked")
        session.editorText = comment.comment.content
        onEditor(EditorRoute(EditorKind.Reply.name, postId, comment.comment.id, comment.creator.address))
    }

    fun edit(comment: CommentView) {
        session.editorText = comment.comment.content
        onEditor(EditorRoute(EditorKind.EditComment.name, targetId = comment.comment.id))
    }

    fun addFilter(filter: PostFilter) {
        session.scope.launch {
            app.settings.update { it.copy(filters = (it.filters + filter).distinct(), filtersOn = true) }
            app.toast("Filter added. Change it in Settings")
        }
    }

    /** Starts a post from what another app shared. */
    fun newPost(shared: PostForm, image: Uri?) = asUser("post") {
        session.editorPost = shared
        session.editorImage = image
        onPostEditor(PostEditorRoute(PostEditorKind.New.name, shared = true))
    }

    /** Starts a post, in [community] if given. */
    fun newPost(community: String?) = asUser("post") {
        session.editorPost = PostForm(community = community.orEmpty())
        onPostEditor(PostEditorRoute(PostEditorKind.New.name))
    }

    fun crosspost(view: PostView) = asUser("crosspost") {
        session.editorPost = crosspost(view.post)
        onPostEditor(PostEditorRoute(PostEditorKind.Crosspost.name, view.post.id))
    }

    fun edit(view: PostView) {
        val post = view.post
        session.editorPost = PostForm(view.community.address, post.name, post.url.orEmpty(), post.body.orEmpty(), post.nsfw)
        onPostEditor(PostEditorRoute(PostEditorKind.Edit.name, post.id))
    }

    fun message(person: Person, quote: String?) = asUser("send messages") {
        session.editorText = quote
        onEditor(EditorRoute(EditorKind.Message.name, targetId = person.id, name = person.address))
    }

    fun delete(view: PostView) {
        ask = Ask.Confirm("Delete this post?", "Delete") { setDeleted(view, true) }
    }

    fun delete(view: CommentView) {
        ask = Ask.Confirm("Delete this comment?", "Delete") { setDeleted(view, true) }
    }

    fun setDeleted(view: PostView, deleted: Boolean) = asUser("delete") {
        session.posts.change(view, { it.copy(post = it.post.copy(deleted = deleted)) }) { api.deletePost(it.post.id, deleted) }
    }

    fun setDeleted(view: CommentView, deleted: Boolean) = asUser("delete") {
        session.comments.change(view, { it.copy(comment = it.comment.copy(deleted = deleted)) }) {
            api.deleteComment(it.comment.id, deleted).keepingPlace(it)
        }
    }

    fun report(view: PostView) { ask = Ask.Report("post") { api.reportPost(view.post.id, it) } }

    fun report(view: CommentView) { ask = Ask.Report("comment") { api.reportComment(view.comment.id, it) } }

    fun block(person: Person) {
        ask = Ask.Confirm("Block ${person.address}? You won't see their posts or comments.", "Block") {
            asUser("block people") {
                session.blockedPeople += person.id
                try {
                    api.blockPerson(person.id, true)
                } catch (e: LemmyException) {
                    session.blockedPeople -= person.id
                    throw e
                }
            }
        }
    }

    fun block(community: Community) {
        ask = Ask.Confirm("Block ${community.address}? You won't see its posts.", "Block") {
            asUser("block communities") {
                session.blockedCommunities += community.id
                try {
                    api.blockCommunity(community.id, true)
                } catch (e: LemmyException) {
                    session.blockedCommunities -= community.id
                    throw e
                }
            }
        }
    }

    fun unblock(person: Person) = asUser("unblock people") {
        api.blockPerson(person.id, false)
        session.blockedPeople -= person.id
        app.toast("Unblocked ${person.address}")
    }

    fun unblock(community: Community) = asUser("unblock communities") {
        api.blockCommunity(community.id, false)
        session.blockedCommunities -= community.id
        app.toast("Unblocked ${community.address}")
    }

    /** How the user's own server writes the name of [community]. */
    fun nameAtHome(community: String) =
        if (preview == null) community else communityNameOn(preview.home.session.host, community, session.host)

    fun isSubscribed(community: String): Boolean {
        val name = nameAtHome(community)
        return (preview?.home ?: this).session.subscriptions.any { it.address == name }
    }

    /** Works for communities the server doesn't have yet too: asking for one as a user makes it fetch them. */
    fun subscribe(address: String, on: Boolean) = asUser("subscribe") {
        if (address in session.joining) return@asUser
        session.joining += address
        try {
            val community = session.subscriptions.firstOrNull { it.address == address } ?: try {
                api.community(address).communityView.community
            } catch (e: LemmyException) {
                throw if (e.isMissing) LemmyException("${session.host} couldn't fetch $address", e) else e
            }
            follow(community, on)
        } finally {
            session.joining -= address
        }
    }

    fun subscribe(community: Community, on: Boolean) {
        if (preview != null) preview.home.subscribe(nameAtHome(community.address), on)
        else asUser("subscribe") { follow(community, on) }
    }

    private suspend fun follow(community: Community, on: Boolean) {
        session.setSubscribed(community, on)
        try {
            val result = api.subscribe(community.id, on)
            val name = community.address
            app.toast(
                when {
                    !on -> "Unsubscribed from $name"
                    result.subscribed == "Pending" -> "Asked to join $name. Its server hasn't answered yet"
                    else -> "Subscribed to $name"
                },
            )
        } catch (e: LemmyException) {
            session.setSubscribed(community, !on)
            throw e
        }
    }

    /** Runs [action] if logged in, and reports what went wrong. Otherwise offers to log in, to do [what]. */
    fun asUser(what: String, action: suspend () -> Unit) {
        if (preview != null) {
            ask = Ask.LeavePreview(what)
            return
        }
        if (!loggedIn) {
            ask = Ask.Login("Log in to $what.")
            return
        }
        session.scope.launch {
            try {
                action()
            } catch (e: LemmyException) {
                if (e.isLoginRefused) session.expired = true else app.toast(e.message.orEmpty())
            }
        }
    }

    // Answers to votes don't name the post, which the inbox needs.
    private fun CommentView.keepingPlace(old: CommentView) = copy(post = post ?: old.post, community = community ?: old.community)
}

/** Shows whatever [Actions.ask] holds. */
@Composable
fun AskDialog(actions: Actions) {
    val close = { actions.ask = null }
    when (val ask = actions.ask) {
        null -> {}
        is Ask.Login -> Dialog(close, "Log in", { close(); actions.onLogin() }) { Text(ask.reason) }
        is Ask.LeavePreview -> Dialog(close, "OK", close, cancel = null) {
            val home = actions.preview?.home?.session?.host
            Text("You're a guest on ${actions.session.host}, so you can't ${ask.what} here. You can on $home, which gets this community's new posts once you subscribe.")
        }
        is Ask.Confirm -> Dialog(close, ask.button, { close(); ask.run() }) { Text(ask.text) }
        is Ask.Filter -> FilterDialog(
            PostFilter(FilterKind.Community, ask.view.community.fullName), close,
            suggest = { kind ->
                when (kind) {
                    FilterKind.Title -> ""
                    FilterKind.Community -> ask.view.community.fullName
                    FilterKind.Site -> ask.view.post.url?.let { hostOf(it).removePrefix("www.") }.orEmpty()
                }
            },
            onSave = actions::addFilter,
        )
        is Ask.Report -> {
            var reason by rememberSaveable { mutableStateOf("") }
            Dialog(close, "Report", enabled = reason.isNotBlank(), onConfirm = {
                close()
                actions.asUser("report") { ask.send(reason.trim()) }
            }) {
                Column {
                    Text("Why should moderators look at this ${ask.what}?")
                    OutlinedTextField(reason, { reason = it }, label = { Text("Reason") })
                }
            }
        }
    }
}

@Composable
fun Dialog(
    onClose: () -> Unit, confirm: String, onConfirm: () -> Unit, enabled: Boolean = true, cancel: String? = "Cancel",
    content: @Composable () -> Unit,
) = AlertDialog(
    onClose, modifier = Modifier.outlined(),
    confirmButton = { TextButton(onConfirm, enabled = enabled) { Text(confirm) } },
    dismissButton = cancel?.let { { TextButton(onClose) { Text(it) } } },
    text = content,
)
