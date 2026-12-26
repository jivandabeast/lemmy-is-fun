package dev.lif.lemmy

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

@Serializable
data class PersonCounts(val postCount: Long = 0, val commentCount: Long = 0)

@Serializable
data class PersonView(val person: Person, val counts: PersonCounts = PersonCounts(), val isAdmin: Boolean = false)

/** Someone's details, with one page of what they wrote, or of what they saved. */
@Serializable
data class PersonResponse(
    val personView: PersonView,
    val posts: List<PostView> = emptyList(),
    val comments: List<CommentView> = emptyList(),
)

sealed interface ProfileItem {
    val key: String
    val published: String
    val score: Long

    data class OnPost(val view: PostView) : ProfileItem {
        override val key get() = "p${view.post.id}"
        override val published get() = view.post.published
        override val score get() = view.counts.score
    }

    data class OnComment(val view: CommentView) : ProfileItem {
        override val key get() = "c${view.comment.id}"
        override val published get() = view.comment.published
        override val score get() = view.counts.score
    }
}

/** The lists on a profile. The [own] ones are only for the logged-in user. */
enum class ProfileList(val label: String, val own: Boolean = false) {
    Overview("overview"), Comments("comments"), Posts("posts"),
    Saved("saved", own = true), Upvoted("upvoted", own = true), Downvoted("downvoted", own = true)
}

/** Only orders that posts and comments can be merged by. */
enum class ProfileSort(val label: String, val api: PostSort) {
    New("new", PostSort.New), Top("top", PostSort.TopAll), Old("old", PostSort.Old);

    val comparator: Comparator<ProfileItem> get() = when (this) {
        New -> compareByDescending { it.published }
        Top -> compareByDescending { it.score }
        Old -> compareBy { it.published }
    }
}

/** Merges the posts and comments of one [list]. */
class ProfilePager(private val api: LemmyApi, private val name: String, private val list: ProfileList, private val sort: ProfileSort) {
    /** Posts and comments come in one answer, so the second list to ask for a page gets the same one. */
    private val pages = mutableMapOf<Int, PersonResponse>()

    private val lock = Mutex()

    private suspend fun page(page: Int) = lock.withLock {
        pages[page] ?: api.person(name, sort.api, page, savedOnly = list == ProfileList.Saved).also { pages[page] = it }
    }

    private val merge = Merge(
        sort.comparator,
        buildList<suspend (Int) -> List<ProfileItem>> {
            if (list != ProfileList.Comments) add { page -> posts(page).map(ProfileItem::OnPost) }
            if (list != ProfileList.Posts) add { page -> comments(page).map(ProfileItem::OnComment) }
        },
    )
    val atEnd get() = merge.atEnd

    suspend fun next(): List<ProfileItem> = merge.next()

    private suspend fun posts(page: Int) = when (list) {
        ProfileList.Upvoted -> api.votedPosts(up = true, sort.api, page)
        ProfileList.Downvoted -> api.votedPosts(up = false, sort.api, page)
        else -> page(page).posts
    }

    private suspend fun comments(page: Int) = when (list) {
        ProfileList.Upvoted -> api.votedComments(up = true, sort, page)
        ProfileList.Downvoted -> api.votedComments(up = false, sort, page)
        else -> page(page).comments
    }
}
