package dev.lif.lemmy

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Reads from a real server. Skipped unless LEMMY_LIVE_HOST is set, e.g. to lemmy.world. */
class LiveServerTest {
    @Test fun `parses real replies`() = runBlocking {
        val host = System.getenv("LEMMY_LIVE_HOST")
        assumeTrue(host != null)
        val api = LemmyV3Client.forHost(host, OkHttpClient())

        assertTrue(api.site().version.isNotEmpty())
        val first = api.posts(Listing.All, null, PostSort.TopDay, null, showNsfw = false)
        assertEquals(LemmyV3Client.PAGE_SIZE, first.posts.size)
        val second = api.posts(Listing.All, null, PostSort.TopDay, first.nextPage, showNsfw = false)
        assertTrue(second.posts.map { it.post.id }.intersect(first.posts.map { it.post.id }.toSet()).size < 5)

        val busiest = first.posts.maxBy { it.counts.comments }
        val comments = api.comments(busiest.post.id, null, CommentSort.Hot)
        println("post has ${busiest.counts.comments} comments, loaded ${comments.size}")
        val rows = CommentTree(comments).rows()
        assertEquals(comments.size, rows.count { it is CommentRow.Item })

        val parent = comments.first { it.counts.childCount > 0 }
        val thread = CommentTree(api.comments(busiest.post.id, parent.comment.id, CommentSort.Hot)).rows()
        assertEquals(parent.comment.id, (thread.first() as CommentRow.Item).view.comment.id)
        assertTrue(thread.size > 1)

        assertTrue(api.popularCommunities(false).isNotEmpty())
        assertTrue(api.searchCommunities("linux").isNotEmpty())
        assertTrue(api.searchPosts("linux", null, PostSort.TopAll, 1).isNotEmpty())
        assertTrue(api.community(busiest.community.address).moderators.size >= 0)
    }
}
