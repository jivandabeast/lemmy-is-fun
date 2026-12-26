package dev.lif.lemmy

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Reads several paged lists as one. Each must already be in the order [comparator] gives, first item smallest. */
class Merge<T>(
    private val comparator: Comparator<T>, sources: List<suspend (page: Int) -> List<T>>,
    private val pageSize: Int = LemmyV3Client.PAGE_SIZE,
) {
    private class Source<T>(val load: suspend (page: Int) -> List<T>) {
        val waiting = ArrayDeque<T>()
        var page = 0
        var done = false
        val dry get() = !done && waiting.isEmpty()
    }

    private val sources = sources.map { Source(it) }
    val atEnd get() = sources.all { it.done && it.waiting.isEmpty() }

    suspend fun next(): List<T> {
        coroutineScope {
            sources.filter { it.dry }.map { source ->
                async {
                    val items = source.load(source.page + 1)
                    source.page++
                    source.done = items.size < pageSize
                    source.waiting += items
                }
            }.awaitAll()
        }
        // Stop when a list runs dry: its next page may hold something that belongs before the other lists' items.
        return buildList {
            while (sources.none { it.dry }) {
                val first = sources.filter { it.waiting.isNotEmpty() }
                    .minWithOrNull { a, b -> comparator.compare(a.waiting.first(), b.waiting.first()) } ?: break
                add(first.waiting.removeFirst())
            }
        }
    }
}
