package dev.lif.lemmy

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class ProfilePagerTest {
    private val ann = Person(1, "ann")
    private var calls = 0
    private val posts = (1..60).map {
        PostView(Post(it.toLong(), "p", published = date(it * 3)), ann, Community(1, "c"), PostAggregates(score = it % 7L))
    }
    private val comments = (1..40).map {
        CommentView(Comment(it.toLong(), path = "0.$it", published = date(it * 2)), ann, CommentAggregates(score = it % 5L))
    }

    private fun date(n: Int) = "2026-01-01T%05d".format(n)
    private fun <T> List<T>.page(n: Int) = drop((n - 1) * LemmyV3Client.PAGE_SIZE).take(LemmyV3Client.PAGE_SIZE)

    private val api = Proxy.newProxyInstance(LemmyApi::class.java.classLoader, arrayOf(LemmyApi::class.java)) { _, method, args ->
        check(method.name == "person")
        calls++
        val page = args[2] as Int
        if (args[1] == PostSort.New) PersonResponse(
            PersonView(ann), posts.sortedByDescending { it.post.published }.page(page),
            comments.sortedByDescending { it.comment.published }.page(page),
        ) else PersonResponse(
            PersonView(ann), posts.sortedByDescending { it.counts.score }.page(page),
            comments.sortedByDescending { it.counts.score }.page(page),
        )
    } as LemmyApi

    private suspend fun all(list: ProfileList, sort: ProfileSort) =
        ProfilePager(api, "ann", list, sort).let { pager -> buildList { while (!pager.atEnd) addAll(pager.next()) } }

    @Test fun `mixes posts and comments in order without losing any`() = runTest {
        val items = all(ProfileList.Overview, ProfileSort.New)
        assertEquals(100, items.map { it.key }.toSet().size)
        assertEquals(items.map { it.published }.sortedDescending(), items.map { it.published })
        assertEquals("one request per page", 3, calls)
        val top = all(ProfileList.Overview, ProfileSort.Top).map { it.score }
        assertEquals(top.sortedDescending(), top)
    }

    @Test fun `shows only comments or posts when asked`() = runTest {
        assertEquals(40, all(ProfileList.Comments, ProfileSort.New).size)
        assertEquals(60, all(ProfileList.Posts, ProfileSort.New).size)
    }
}
