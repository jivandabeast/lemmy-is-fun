package dev.lif.lemmy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommentTreeTest {
    private fun comment(path: String, children: Int = 0) = CommentView(
        Comment(id = path.substringAfterLast('.').toLong(), path = path),
        Person(1, "someone"),
        CommentAggregates(childCount = children),
    )

    private fun List<CommentRow>.ids() = map { (it as CommentRow.Item).view.comment.id }

    private val sample = listOf(
        comment("0.1", 3), comment("0.5"), comment("0.1.2", 1), comment("0.1.4"), comment("0.1.2.3"),
    )

    @Test fun `nests replies and keeps sibling order`() {
        val rows = CommentTree(sample).rows()
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), rows.ids())
        assertEquals(listOf(0, 1, 2, 1, 0), rows.map { it.depth })
    }

    @Test fun `collapsing hides replies and reports how many`() {
        val rows = CommentTree(sample).rows(setOf(1L))
        assertEquals(listOf(1L, 5L), rows.ids())
        assertEquals(3, (rows[0] as CommentRow.Item).hiddenReplies)
    }

    @Test fun `replies whose parent is missing become roots`() {
        val rows = CommentTree(listOf(comment("0.7.8", 1), comment("0.7.8.9"))).rows()
        assertEquals(listOf(0, 1), rows.map { it.depth })
    }

    @Test fun `offers to continue only at the depth limit`() {
        assertEquals(1, CommentTree(listOf(comment("0.1", 4))).rows().size)
        val chain = (1..8).map { depth -> comment("0." + (1..depth).joinToString("."), 10 - depth) }
        val last = CommentTree(chain).rows().last()
        assertEquals(CommentRow.Continue(8, 2, 8), last)
    }

    @Test fun `next and previous visit top-level comments only`() {
        val rows = CommentTree(sample).rows() // 1 > (2 > 3), 4; then 5
        assertEquals(4, rows.nextFrom(0))
        assertEquals(4, rows.nextFrom(1))
        assertNull(rows.nextFrom(4))
        assertEquals(0, rows.previousFrom(4))
        assertEquals(0, rows.previousFrom(3))
        assertNull(rows.previousFrom(0))
    }

    @Test fun `parent and child move one level`() {
        val rows = CommentTree(sample).rows()
        assertEquals(1, rows.childOf(0))
        assertEquals(2, rows.childOf(1))
        assertNull(rows.childOf(2))
        assertNull(rows.childOf(4))
        assertEquals(1, rows.parentOf(2))
        assertEquals(0, rows.parentOf(3))
        assertNull(rows.parentOf(4))
    }

    @Test fun `a collapsed comment has no child to visit`() {
        assertNull(CommentTree(sample).rows(setOf(1L)).childOf(0))
    }
}
