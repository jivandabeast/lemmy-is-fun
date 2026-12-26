package dev.lif.lemmy

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class InboxPagerTest {
    private val me = Person(1, "me")
    private val ann = Person(2, "ann")

    private fun reply(day: Int, path: String = "0.$day") =
        InboxItem.OnComment(day.toLong(), false, CommentView(Comment(day.toLong(), path = path, published = date(day)), ann), false)

    private fun message(day: Int, from: Person) =
        InboxItem.Message(MessageView(PrivateMessage(day.toLong(), published = date(day)), from, if (from == me) ann else me), false)

    private fun date(day: Int) = "2026-01-01T%05d".format(day)

    private class Lists(val replies: List<InboxItem>, val messages: List<InboxItem>)

    private fun pager(lists: Lists, filter: InboxFilter) = InboxPager(
        Proxy.newProxyInstance(LemmyApi::class.java.classLoader, arrayOf(LemmyApi::class.java)) { _, method, args ->
            val all = when (method.name) { "replies" -> lists.replies; "messages" -> lists.messages; else -> emptyList() }
            all.drop((args[1] as Int - 1) * LemmyV3Client.PAGE_SIZE).take(LemmyV3Client.PAGE_SIZE)
        } as LemmyApi,
        filter, me.id,
    )

    private suspend fun InboxPager.all() = buildList { while (!atEnd) addAll(next()) }

    @Test fun `merges long lists in date order without losing any`() = runTest {
        val replies = (1..60).map { reply(it * 2) }.reversed()
        val messages = (1..30).map { message(it * 7 + 1, ann) }.reversed()
        val items = pager(Lists(replies, messages), InboxFilter.All).all()
        assertEquals(90, items.size)
        assertEquals(items.sortedByDescending { it.published }, items)
    }

    @Test fun `sent holds only my messages and the rest never do`() = runTest {
        val lists = Lists(emptyList(), listOf(message(2, me), message(1, ann)))
        assertEquals(listOf("p2"), pager(lists, InboxFilter.Sent).all().map { it.key })
        assertEquals(listOf("p1"), pager(lists, InboxFilter.All).all().map { it.key })
    }

    @Test fun `tells replies to posts from replies to comments`() = runTest {
        val lists = Lists(listOf(reply(2, "0.1.2"), reply(1)), emptyList())
        assertEquals(listOf("r2"), pager(lists, InboxFilter.CommentReplies).all().map { it.key })
        assertEquals(listOf("r1"), pager(lists, InboxFilter.PostReplies).all().map { it.key })
    }

    @Test fun `an empty inbox ends at once`() = runTest {
        val pager = pager(Lists(emptyList(), emptyList()), InboxFilter.All)
        assertTrue(pager.next().isEmpty() && pager.atEnd)
    }
}
