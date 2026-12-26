package dev.lif.lemmy

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** Orders that every server can sort its own communities by, and that can be compared between servers. */
enum class CommunitySort(val label: String, val api: PostSort) {
    Active("most active", PostSort.TopMonth), Subscribers("most subscribers", PostSort.TopAll);

    fun count(view: CommunityView) = when (this) {
        Active -> view.counts.usersActiveMonth
        Subscribers -> view.counts.subscribers
    }
}

/** A community as described by [host], the server it lives on. */
data class FoundCommunity(val host: String, val view: CommunityView) {
    val address get() = "${view.community.name}@$host"
}

/** Reads the communities of several servers as one list. A server that fails is left out and listed in [failed]. */
class CommunityPager(
    servers: Map<String, LemmyApi>, sort: CommunitySort, showNsfw: Boolean, private val timeoutMillis: Long = 12_000,
) {
    /** What went wrong, by server. */
    val failed = mutableMapOf<String, String>()

    private val merge = Merge(
        compareByDescending<FoundCommunity> { sort.count(it.view) },
        servers.map { (host, api) ->
            { page: Int ->
                try {
                    withTimeout(timeoutMillis) { api.localCommunities(sort, page, showNsfw) }.map { FoundCommunity(host, it) }
                } catch (_: TimeoutCancellationException) {
                    failed[host] = "$host took too long to answer"
                    emptyList()
                } catch (e: LemmyException) {
                    failed[host] = e.message.orEmpty()
                    emptyList()
                }
            }
        },
        PAGE_SIZE,
    )
    val atEnd get() = merge.atEnd

    suspend fun next(): List<FoundCommunity> = merge.next()

    companion object {
        const val PAGE_SIZE = 50
    }
}

/** How [name], as written on [host], is written on [home]: without the server for a community of [home] itself. */
fun communityNameOn(home: String, name: String, host: String): String =
    (if ('@' in name) name else "$name@$host").removeSuffix("@$home")
