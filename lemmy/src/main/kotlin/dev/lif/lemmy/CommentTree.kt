package dev.lif.lemmy

/** One line in the flattened comment list. */
sealed interface CommentRow {
    val depth: Int

    data class Item(val view: CommentView, override val depth: Int, val hiddenReplies: Int?) : CommentRow {
        val collapsed get() = hiddenReplies != null
    }

    /** Replies too deep for the first request. They open on their own page. */
    data class Continue(val parentId: Long, val count: Int, override val depth: Int) : CommentRow
}

/** Rebuilds nesting from Lemmy's flat list, keeping the server's order among siblings. */
class CommentTree(comments: List<CommentView>) {
    private val byId = comments.associateBy { it.comment.id }
    private val children = byId.values.groupBy { view -> view.comment.parentId?.takeIf { it in byId } }

    fun rows(collapsed: Set<Long> = emptySet()): List<CommentRow> = buildList {
        fun visit(view: CommentView, depth: Int) {
            val id = view.comment.id
            val replies = children[id].orEmpty()
            val hidden = if (id in collapsed) maxOf(view.counts.childCount, replies.size) else null
            add(CommentRow.Item(view, depth, hidden))
            if (hidden != null) return
            replies.forEach { visit(it, depth + 1) }
            // Shallower gaps are removed or blocked replies, which can't be loaded.
            if (replies.isEmpty() && view.counts.childCount > 0 && depth >= LemmyV3Client.COMMENT_DEPTH - 1) {
                add(CommentRow.Continue(id, view.counts.childCount, depth + 1))
            }
        }
        children[null].orEmpty().forEach { visit(it, 0) }
    }
}

/** Index of the next top-level comment, or null at the end. */
fun List<CommentRow>.nextFrom(index: Int): Int? =
    (index + 1..lastIndex).firstOrNull { this[it] is CommentRow.Item && this[it].depth == 0 }

/** Index of the previous top-level comment, which is this comment's own root when it is a reply. */
fun List<CommentRow>.previousFrom(index: Int): Int? =
    (index - 1 downTo 0).firstOrNull { this[it] is CommentRow.Item && this[it].depth == 0 }

fun List<CommentRow>.parentOf(index: Int): Int? =
    (index - 1 downTo 0).firstOrNull { this[it].depth < this[index].depth }

/** Index of the first visible reply. */
fun List<CommentRow>.childOf(index: Int): Int? =
    (index + 1).takeIf { it <= lastIndex && this[it] is CommentRow.Item && this[it].depth > this[index].depth }
