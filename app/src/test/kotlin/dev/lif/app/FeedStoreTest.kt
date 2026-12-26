package dev.lif.app

import dev.lif.lemmy.Community
import dev.lif.lemmy.Person
import dev.lif.lemmy.Post
import dev.lif.lemmy.PostSort
import dev.lif.lemmy.PostView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class FeedStoreTest {
    private fun posts(n: Int) = (1L..n).map { PostView(Post(it, "Post $it"), Person(1, "ann"), Community(1, "c"), myVote = 1) }
    private fun feed(posts: List<PostView>) = SavedFeed("me@a", "All", PostSort.Hot, false, posts, "cursor", false, 7, 42)
    private val file = File.createTempFile("feed", ".json").apply { delete(); deleteOnExit() }

    @Test fun `comes back the same after a restart`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val feed = feed(posts(30))
        FeedStore(file, scope).save(feed)
        scope.coroutineContext.job.children.forEach { it.join() }
        val next = FeedStore(file, scope)
        next.load()
        assertEquals(feed, next.saved)
    }

    @Test fun `starts empty when the file is missing or damaged`() = runBlocking {
        val store = FeedStore(file, CoroutineScope(Dispatchers.Default))
        store.load()
        assertNull(store.saved)
        file.writeText("{\"owner\":")
        store.load()
        assertNull(store.saved)
    }

    @Test fun `drops posts far above the reader but none below`() {
        val all = posts(1000)
        val kept = all.trimmedAround(topPost = 900)
        assertEquals(400, kept.size)
        assertEquals(1000L, kept.last().post.id)
        assertEquals("the reader near the top keeps everything below", 941, all.trimmedAround(topPost = 120).size)
        assertEquals(50, posts(50).trimmedAround(topPost = 40).size)
    }
}
