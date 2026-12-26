package dev.lif.lemmy

import kotlinx.serialization.Serializable

@Serializable
data class CommentReply(val id: Long, val read: Boolean = false, val published: String = "")

@Serializable
data class ReplyView(
    val commentReply: CommentReply,
    val comment: Comment,
    val creator: Person,
    val post: Post,
    val community: Community,
    val counts: CommentAggregates = CommentAggregates(),
    val myVote: Int? = null,
    val saved: Boolean = false,
)

@Serializable
data class MentionView(
    val personMention: CommentReply,
    val comment: Comment,
    val creator: Person,
    val post: Post,
    val community: Community,
    val counts: CommentAggregates = CommentAggregates(),
    val myVote: Int? = null,
    val saved: Boolean = false,
)

@Serializable
data class PrivateMessage(
    val id: Long, val content: String = "", val read: Boolean = false, val deleted: Boolean = false,
    val published: String = "", val creatorId: Long = 0, val recipientId: Long = 0,
)

@Serializable
data class MessageView(val privateMessage: PrivateMessage, val creator: Person, val recipient: Person)

@Serializable
data class UnreadCount(val replies: Int = 0, val mentions: Int = 0, val privateMessages: Int = 0) {
    val total get() = replies + mentions + privateMessages
}

@Serializable
data class RepliesResponse(val replies: List<ReplyView> = emptyList())

@Serializable
data class MentionsResponse(val mentions: List<MentionView> = emptyList())

@Serializable
data class MessagesResponse(val privateMessages: List<MessageView> = emptyList())

@Serializable
data class MessageResponse(val privateMessageView: MessageView)

/** Lemmy keeps replies, mentions and messages apart. The inbox shows them as one list. */
sealed interface InboxItem {
    val key: String
    val published: String
    val read: Boolean

    data class OnComment(val id: Long, val mention: Boolean, val view: CommentView, override val read: Boolean) : InboxItem {
        override val key get() = (if (mention) "m" else "r") + id
        override val published get() = view.comment.published
    }

    data class Message(val view: MessageView, override val read: Boolean) : InboxItem {
        override val key get() = "p${view.privateMessage.id}"
        override val published get() = view.privateMessage.published
    }
}

enum class InboxFilter(val label: String) {
    All("all"), Unread("unread"), CommentReplies("comment replies"), PostReplies("post replies"),
    Mentions("mentions"), Messages("messages"), Sent("sent")
}

/** Reads the three lists page by page and merges them, newest first. */
class InboxPager(private val api: LemmyApi, private val filter: InboxFilter, private val myId: Long) {
    private val merge = run {
        val unread = filter == InboxFilter.Unread
        val everything = filter == InboxFilter.All || unread
        Merge(
            compareByDescending(InboxItem::published),
            buildList<suspend (Int) -> List<InboxItem>> {
                if (everything || filter == InboxFilter.CommentReplies || filter == InboxFilter.PostReplies) add { api.replies(unread, it) }
                if (everything || filter == InboxFilter.Mentions) add { api.mentions(unread, it) }
                if (everything || filter == InboxFilter.Messages || filter == InboxFilter.Sent) add { api.messages(unread, it) }
            },
        )
    }
    val atEnd get() = merge.atEnd

    /** The next items in date order. Can be empty before the end when a page held nothing the filter wants. */
    suspend fun next(): List<InboxItem> = merge.next().filter(::wanted)

    private fun wanted(item: InboxItem) = when (item) {
        is InboxItem.Message -> (item.view.creator.id == myId) == (filter == InboxFilter.Sent)
        is InboxItem.OnComment -> when (filter) {
            InboxFilter.CommentReplies -> item.view.comment.parentId != null
            InboxFilter.PostReplies -> item.view.comment.parentId == null
            else -> true
        }
    }
}
