package dev.lif.lemmy

import java.lang.reflect.Proxy
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class CommunityPagerTest {
    private fun server(answer: (sort: CommunitySort, page: Int) -> Any?) =
        Proxy.newProxyInstance(LemmyApi::class.java.classLoader, arrayOf(LemmyApi::class.java)) { _, method, args ->
            check(method.name == "localCommunities")
            answer(args[0] as CommunitySort, args[1] as Int)
        } as LemmyApi

    private fun serverWith(count: Int, step: Int) = server { sort, page ->
        (1..count).map { CommunityView(Community(it.toLong(), "c$it"), CommunityAggregates(subscribers = it * 7L % 100, usersActiveMonth = it.toLong() * step)) }
            .sortedByDescending(sort::count).drop((page - 1) * CommunityPager.PAGE_SIZE).take(CommunityPager.PAGE_SIZE)
    }

    private suspend fun CommunityPager.all() = buildList { while (!atEnd) addAll(next()) }

    @Test fun `puts the communities of all servers in one order`() = runTest {
        for (sort in CommunitySort.entries) {
            val found = CommunityPager(mapOf("a.example" to serverWith(120, 3), "b.example" to serverWith(30, 10)), sort, false).all()
            assertEquals(150, found.map { it.address }.toSet().size)
            assertEquals(found.map { sort.count(it.view) }.sortedDescending(), found.map { sort.count(it.view) })
        }
    }

    private val slow = object : LemmyApi by server({ _, _ -> null }) {
        override suspend fun localCommunities(sort: CommunitySort, page: Int, showNsfw: Boolean) = awaitCancellation()
    }
    private val failing = object : LemmyApi by server({ _, _ -> null }) {
        override suspend fun localCommunities(sort: CommunitySort, page: Int, showNsfw: Boolean) = throw LemmyException("No")
    }

    @Test fun `leaves out servers that fail or don't answer`() = runTest {
        val pager = CommunityPager(
            mapOf(
                "good.example" to serverWith(10, 1),
                "bad.example" to failing,
                "slow.example" to slow,
            ),
            CommunitySort.Active, false,
        )
        assertEquals(10, pager.all().size)
        assertEquals(setOf("bad.example", "slow.example"), pager.failed.keys)
    }

    @Test fun `writes names the way another server does`() {
        assertEquals("linux@lemmy.ml", communityNameOn("home.example", "linux", "lemmy.ml"))
        assertEquals("linux", communityNameOn("lemmy.ml", "linux", "lemmy.ml"))
        assertEquals("cats", communityNameOn("home.example", "cats@home.example", "lemmy.ml"))
        assertEquals("dogs@far.example", communityNameOn("home.example", "dogs@far.example", "lemmy.ml"))
    }

    /** Skipped unless LEMMY_LIVE_HOST lists servers, separated by commas. */
    @Test fun `reads real servers in order`() = runBlocking {
        val hosts = System.getenv("LEMMY_LIVE_HOST")?.split(',')
        assumeTrue(hosts != null)
        val http = OkHttpClient()
        for (sort in CommunitySort.entries) {
            val pager = CommunityPager(hosts!!.associateWith { LemmyV3Client.forHost(it, http) }, sort, false)
            val found = pager.next() + pager.next()
            println("$sort: ${found.take(5).map { "${it.address} ${sort.count(it.view)}" }}, ${found.size} in all, failed ${pager.failed}")
            assertTrue(found.size > 50)
            assertEquals(found.map { sort.count(it.view) }.sortedDescending(), found.map { sort.count(it.view) })
        }
    }
}
