package dev.lif.lemmy

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Runs against dev/test-server.sh. Skipped unless LEMMY_TEST_SERVER is set, to `localhost:8536`. */
class AccountServerTest {
    private val host = System.getenv("LEMMY_TEST_SERVER").orEmpty()
    private val http = OkHttpClient()
    private lateinit var tester: LemmyApi
    private lateinit var other: LemmyApi

    private suspend fun logIn(name: String): LemmyApi {
        delay(1100) // Lemmy refuses a second login by the same user within one second.
        return LemmyV3Client.forHost(host, http, LemmyV3Client.forHost(host, http).login(name, "lif-test-only", null))
    }

    private companion object {
        /** One login per user for all the tests. */
        val shared = mutableMapOf<String, LemmyApi>()
    }

    @Before fun start() = runBlocking {
        assumeTrue(host.isNotEmpty())
        tester = shared.getOrPut("tester") { logIn("tester") }
        other = shared.getOrPut("other") { logIn("other") }
    }

    private suspend fun posts(api: LemmyApi, saved: Boolean = false) =
        api.posts(Listing.All, null, PostSort.New, null, showNsfw = false, savedOnly = saved).posts

    @Test fun `votes, saves and hides posts`() = runBlocking {
        val post = posts(tester).first { it.post.name == "Filler post 1" }
        val voted = post.voted(-1)
        assertEquals(voted.counts.score, tester.votePost(post.post.id, -1).counts.score)
        assertEquals(post.counts.score, tester.votePost(post.post.id, 0).counts.score)
        assertTrue(tester.savePost(post.post.id, true).saved)
        assertTrue(posts(tester, saved = true).any { it.post.id == post.post.id })
        tester.savePost(post.post.id, false)
        tester.hidePost(post.post.id, true)
        assertFalse(posts(tester).any { it.post.id == post.post.id })
        tester.hidePost(post.post.id, false)
        assertTrue(posts(tester).any { it.post.id == post.post.id })
        tester.markPostRead(post.post.id)
        assertTrue(posts(tester).first { it.post.id == post.post.id }.read)
    }

    @Test fun `writes, edits, votes on and deletes comments`() = runBlocking {
        val post = posts(tester).first { it.post.name == "Filler post 2" }.post.id
        val top = other.createComment(post, null, "top")
        assertEquals(1, top.myVote)
        val reply = tester.createComment(post, top.comment.id, "reply")
        assertEquals(top.comment.id, reply.comment.parentId)
        assertEquals(post, reply.post?.id)
        assertEquals("changed", tester.editComment(reply.comment.id, "changed").comment.content)
        assertEquals(-1, tester.voteComment(top.comment.id, -1).myVote)
        assertTrue(tester.saveComment(top.comment.id, true).saved)
        assertTrue(tester.deleteComment(reply.comment.id, true).comment.deleted)
        assertFalse(tester.deleteComment(reply.comment.id, false).comment.deleted)
        tester.reportComment(top.comment.id, "testing")
    }

    @Test fun `reads and answers the inbox`() = runBlocking {
        val me = tester.site().myUser!!.localUserView.person.id
        val post = posts(tester).first { it.post.name == "Filler post 3" }.post.id
        val mine = tester.createComment(post, null, "mine")
        other.createComment(post, mine.comment.id, "to you")
        other.sendMessage(me, "psst")
        val before = tester.unreadCount().total
        val items = InboxPager(tester, InboxFilter.Unread, me).next()
        assertEquals(before, items.size)
        val reply = items.filterIsInstance<InboxItem.OnComment>().first { it.view.comment.content == "to you" }
        assertEquals(post, reply.view.post?.id)
        tester.markRead(reply, true)
        assertEquals(before - 1, tester.unreadCount().total)
        tester.markRead(reply, false)
        assertEquals(before, tester.unreadCount().total)
        val message = items.filterIsInstance<InboxItem.Message>().first()
        tester.markRead(message, true)
        assertEquals("hello", tester.sendMessage(message.view.creator.id, "hello").privateMessage.content)
        assertEquals("hello", (InboxPager(tester, InboxFilter.Sent, me).next().first() as InboxItem.Message).view.privateMessage.content)
    }

    @Test fun `creates, edits and crossposts posts with a picture`() = runBlocking {
        val community = other.community("testing").communityView.community.id
        val png = java.util.Base64.getDecoder()
            .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")
        val image = other.uploadImage(ImageUpload("picture.png", "image/png", png.size.toLong()) { png.inputStream() }) {}
        val made = other.createPost(community, PostForm(title = "With a picture", url = image.url, text = "body"))
        assertEquals(image.url, made.post.url)
        val copy = other.createPost(community, crosspost(made.post))
        assertEquals("cross-posted from: ${made.post.apId}\n\n> body", copy.post.body)
        val edited = other.editPost(made.post.id, PostForm(title = "Without one", nsfw = true)).post
        assertEquals("Without one", edited.name)
        assertNull(edited.url)
        assertTrue(edited.body.isNullOrEmpty())
        assertTrue(edited.nsfw)
        other.deletePost(made.post.id, true)
        other.deletePost(copy.post.id, true)
        other.deleteImage(image)
    }

    @Test fun `subscribes, edits a post and logs out`() = runBlocking {
        val community = other.community("testing").communityView.community.id
        assertTrue(other.subscribe(community, true).isSubscribed)
        assertTrue(other.site().myUser!!.follows.any { it.community.id == community })
        assertFalse(other.subscribe(community, false).isSubscribed)
        val filler = posts(other).first { it.post.name == "Filler post 4" }.post.id
        assertEquals("new text", other.editPost(filler, PostForm(title = "Filler post 4", text = "new text")).post.body)
        val leaving = logIn("other")
        assertNotNull(leaving.site().myUser)
        leaving.logout()
        assertNull(leaving.site().myUser)
    }

    @Test fun `reads profiles, votes and blocks`() = runBlocking {
        suspend fun list(api: LemmyApi, name: String, list: ProfileList) =
            ProfilePager(api, name, list, ProfileSort.New).let { pager -> buildList { while (!pager.atEnd) addAll(pager.next()) } }
        val post = posts(tester).first { it.post.name == "Filler post 5" }.post.id
        tester.votePost(post, 1)
        tester.savePost(post, true)
        val overview = list(tester, "other", ProfileList.Overview)
        assertTrue(overview.any { it is ProfileItem.OnPost } && overview.any { it is ProfileItem.OnComment })
        assertTrue(overview.filterIsInstance<ProfileItem.OnComment>().all { it.view.post != null && it.view.community != null })
        assertTrue(list(tester, "tester", ProfileList.Upvoted).any { it.key == "p$post" })
        assertFalse(list(tester, "tester", ProfileList.Downvoted).any { it.key == "p$post" })
        assertTrue(list(tester, "tester", ProfileList.Saved).any { it.key == "p$post" })
        val other = tester.person("other", PostSort.New, 1, savedOnly = false).personView.person
        tester.blockPerson(other.id, true)
        assertEquals(listOf(other.id), tester.site().myUser!!.personBlocks.map { it.target.id })
        tester.blockPerson(other.id, false)
        assertTrue(tester.site().myUser!!.personBlocks.isEmpty())
    }
}
