package dev.lif.lemmy

import java.io.File
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cache
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LemmyClientTest {
    private val server = MockWebServer()
    private lateinit var api: LemmyApi

    @Before fun start() {
        server.start()
        api = LemmyV3Client(server.url("/"), OkHttpClient())
    }

    @After fun stop() = server.close()

    private fun reply(body: String, code: Int = 200) = server.enqueue(MockResponse(code = code, body = body))

    @Test fun `reads posts and passes the cursor on`() = runBlocking {
        reply(
            """{"posts":[{"post":{"id":7,"name":"Hi","thumbnail_url":"https://t","future_field":1},
            "creator":{"id":1,"name":"ann","actor_id":"https://far.example/u/ann","local":false},
            "community":{"id":2,"name":"linux"},"counts":{"score":-3,"comments":9}}],"next_page":"Pabc"}""",
        )
        val result = api.posts(Listing.Local, "linux", PostSort.TopDay, "Pprev", showNsfw = false)
        assertEquals("Pabc", result.nextPage)
        val post = result.posts.single()
        assertEquals("https://t", post.post.thumbnailUrl)
        assertEquals("ann@far.example", post.creator.address)
        assertEquals(-3L, post.counts.score)

        val url = server.takeRequest().url
        assertEquals("/api/v3/post/list", url.encodedPath)
        assertEquals("Local", url.queryParameter("type_"))
        assertEquals("TopDay", url.queryParameter("sort"))
        assertEquals("Pprev", url.queryParameter("page_cursor"))
    }

    @Test fun `explains server errors`() {
        reply("""{"error":"couldnt_find_community"}""", 404)
        val e = assertThrows(LemmyException::class.java) { runBlocking { api.community("nope") } }
        assertEquals("${server.hostName}: couldnt find community", e.message)
    }

    @Test fun `explains replies that are not from Lemmy`() {
        reply("<html></html>")
        assertThrows(LemmyException::class.java) { runBlocking { api.site() } }
    }

    @Test fun `sends the login and keeps personal answers out of the cache`() = runBlocking {
        val cached = OkHttpClient.Builder().cache(Cache(File.createTempFile("lif", null).apply { delete() }, 1_000_000)).build()
        val site = """{"site_view":{"site":{"name":"x"}}}"""
        repeat(2) { server.enqueue(MockResponse(body = site, headers = headersOf("cache-control", "max-age=60"))) }
        LemmyV3Client(server.url("/"), cached, "secret").site()
        LemmyV3Client(server.url("/"), cached).site() // Must not be served the logged-in answer.
        assertEquals("Bearer secret", server.takeRequest().headers["Authorization"])
        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test fun `sends fields as JSON and leaves out missing ones`() = runBlocking {
        reply("""{"comment_view":{"comment":{"id":5,"path":"0.5"},"creator":{"id":1,"name":"ann"},"my_vote":1}}""")
        assertEquals(1, api.createComment(9, null, "say \"hi\"\n").myVote)
        val request = server.takeRequest()
        assertEquals("POST /api/v3/comment", request.method + " " + request.url.encodedPath)
        assertEquals("""{"post_id":9,"content":"say \"hi\"\n"}""", request.body?.utf8())
    }

    @Test fun `recognises a refused login`() {
        reply("""{"error":"incorrect_login"}""", 401)
        assertTrue(assertThrows(LemmyException::class.java) { runBlocking { api.login("a", "b", null) } }.isLoginRefused)
    }

    @Test fun `accepts a local test server only when asked`() {
        assertNull(LemmyV3Client.parseHost("localhost:8536"))
        assertEquals("localhost:8536", LemmyV3Client.parseHost("localhost:8536", allowLocal = true))
        assertNull(LemmyV3Client.parseHost("localhost:8536@evil.example", allowLocal = true))
    }

    @Test fun `cleans up server addresses`() {
        assertEquals("lemmy.world", LemmyV3Client.parseHost(" https://Lemmy.World/c/all "))
        assertEquals("lemmy.ml", LemmyV3Client.parseHost("lemmy.ml"))
        assertNull(LemmyV3Client.parseHost("lemmy"))
        assertNull(LemmyV3Client.parseHost("me@lemmy.ml"))
        assertNull(LemmyV3Client.parseHost(""))
    }
}
