package dev.lif.lemmy

import kotlinx.serialization.Serializable

// Subset of the Lemmy v3 API that the app uses. Most fields have defaults so
// small differences between server versions don't break parsing.

@Serializable
data class Community(
    val id: Long,
    val name: String,
    val title: String = name,
    val description: String? = null,
    val actorId: String = "",
    val local: Boolean = true,
    val nsfw: Boolean = false,
    val icon: String? = null,
)

@Serializable
data class CommunityAggregates(
    val subscribers: Long = 0,
    val posts: Long = 0,
    val comments: Long = 0,
    val usersActiveMonth: Long = 0,
)

@Serializable
data class CommunityView(
    val community: Community,
    val counts: CommunityAggregates = CommunityAggregates(),
    /** `Pending` means the community's own server hasn't confirmed yet. */
    val subscribed: String = "NotSubscribed",
) {
    val isSubscribed get() = subscribed != "NotSubscribed"
}

@Serializable
data class Person(
    val id: Long,
    val name: String,
    val displayName: String? = null,
    val actorId: String = "",
    val local: Boolean = true,
    val botAccount: Boolean = false,
    val bio: String? = null,
    val published: String = "",
)

@Serializable
data class Post(
    val id: Long,
    val name: String,
    val url: String? = null,
    val body: String? = null,
    val published: String = "",
    val updated: String? = null,
    val removed: Boolean = false,
    val deleted: Boolean = false,
    val locked: Boolean = false,
    val nsfw: Boolean = false,
    val thumbnailUrl: String? = null,
    val embedVideoUrl: String? = null,
    val urlContentType: String? = null,
    val apId: String = "",
    val featuredCommunity: Boolean = false,
    val featuredLocal: Boolean = false,
)

@Serializable
data class PostAggregates(val score: Long = 0, val comments: Long = 0)

@Serializable
data class PostView(
    val post: Post,
    val creator: Person,
    val community: Community,
    val counts: PostAggregates = PostAggregates(),
    val creatorIsModerator: Boolean = false,
    val creatorIsAdmin: Boolean = false,
    val imageDetails: ImageDetails? = null,
    val myVote: Int? = null,
    val saved: Boolean = false,
    val read: Boolean = false,
    val hidden: Boolean = false,
)

/** Size of a post's picture, on servers that send it. */
@Serializable
data class ImageDetails(val width: Int = 0, val height: Int = 0)

@Serializable
data class Comment(
    val id: Long,
    val content: String = "",
    val path: String,
    val published: String = "",
    val updated: String? = null,
    val removed: Boolean = false,
    val deleted: Boolean = false,
    val distinguished: Boolean = false,
    val apId: String = "",
) {
    /** Lemmy paths look like `0.12.34`: a fixed root, then each ancestor, then this comment. */
    val parentId: Long? get() = path.split('.').dropLast(1).lastOrNull()?.toLongOrNull()?.takeIf { it != 0L }
}

@Serializable
data class CommentAggregates(val score: Long = 0, val childCount: Int = 0)

@Serializable
data class CommentView(
    val comment: Comment,
    val creator: Person,
    val counts: CommentAggregates = CommentAggregates(),
    val creatorIsModerator: Boolean = false,
    val creatorIsAdmin: Boolean = false,
    val myVote: Int? = null,
    val saved: Boolean = false,
    val post: Post? = null,
    val community: Community? = null,
)

@Serializable
data class ModeratorView(val moderator: Person)

@Serializable
data class Site(
    val name: String,
    val description: String? = null,
    val sidebar: String? = null,
)

@Serializable
data class SiteView(val site: Site, val localSite: LocalSite = LocalSite())

@Serializable
data class LocalSite(val enableDownvotes: Boolean = true)

@Serializable
data class SiteResponse(val siteView: SiteView, val version: String = "", val myUser: MyUser? = null)

/** The logged-in user, as the server sees them. */
@Serializable
data class MyUser(
    val localUserView: LocalUserView,
    val follows: List<Follow> = emptyList(),
    val personBlocks: List<PersonBlock> = emptyList(),
    val communityBlocks: List<CommunityBlock> = emptyList(),
)

@Serializable
data class PersonBlock(val target: Person)

@Serializable
data class CommunityBlock(val community: Community)

@Serializable
data class LocalUserView(val localUser: LocalUser = LocalUser(), val person: Person)

@Serializable
data class LocalUser(val defaultListingType: String = Listing.All.name)

@Serializable
data class Follow(val community: Community)

@Serializable
data class LoginResponse(
    val jwt: String? = null,
    val registrationCreated: Boolean = false,
    val verifyEmailSent: Boolean = false,
)

@Serializable
data class PostsResponse(val posts: List<PostView> = emptyList(), val nextPage: String? = null)

@Serializable
data class PostResponse(val postView: PostView)

@Serializable
data class CommentResponse(val commentView: CommentView)

@Serializable
data class CommentsResponse(val comments: List<CommentView> = emptyList())

@Serializable
data class CommunitiesResponse(val communities: List<CommunityView> = emptyList())

@Serializable
data class CommunityResponse(
    val communityView: CommunityView,
    val moderators: List<ModeratorView> = emptyList(),
)

@Serializable
data class SearchResponse(
    val posts: List<PostView> = emptyList(),
    val communities: List<CommunityView> = emptyList(),
)

enum class Listing { All, Local, Subscribed }

enum class PostSort(val label: String) {
    Active("active"),
    Hot("hot"),
    New("new"),
    Scaled("scaled"),
    TopHour("hour"),
    TopSixHour("6 hours"),
    TopTwelveHour("12 hours"),
    TopDay("day"),
    TopWeek("week"),
    TopMonth("month"),
    TopThreeMonths("3 months"),
    TopSixMonths("6 months"),
    TopNineMonths("9 months"),
    TopYear("year"),
    TopAll("all time"),
    Controversial("controversial"),
    MostComments("most comments"),
    NewComments("new comments"),
    Old("old");

    val isTop get() = name.startsWith("Top")
}

enum class CommentSort { Hot, Top, New, Controversial, Old }

fun hostOf(actorId: String): String = actorId.substringAfter("://", "").substringBefore('/')

/** `name` for communities on the current server, `name@host` for the rest. */
val Community.address: String get() = if (local || actorId.isEmpty()) name else "$name@${hostOf(actorId)}"

val Person.address: String get() = if (local || actorId.isEmpty()) name else "$name@${hostOf(actorId)}"

/** The same post after voting [direction] (1 or -1). Voting the same way twice takes the vote back. */
fun PostView.voted(direction: Int): PostView {
    val vote = nextVote(myVote, direction)
    return copy(myVote = vote, counts = counts.copy(score = counts.score + vote - (myVote ?: 0)))
}

fun CommentView.voted(direction: Int): CommentView {
    val vote = nextVote(myVote, direction)
    return copy(myVote = vote, counts = counts.copy(score = counts.score + vote - (myVote ?: 0)))
}

private fun nextVote(current: Int?, direction: Int) = if (current == direction) 0 else direction
