package dev.lif.app

import dev.lif.lemmy.PostSort
import dev.lif.lemmy.PostView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** The main feed as the user left it. */
@Serializable
data class SavedFeed(
    /** Server and account it belongs to. */
    val owner: String,
    val listing: String,
    val sort: PostSort,
    val showNsfw: Boolean,
    val posts: List<PostView>,
    val cursor: String?,
    val atEnd: Boolean,
    /** The post at the top of the screen, and how many pixels of it had scrolled away. */
    val topPost: Long,
    val offset: Int,
)

/** Keeps the main feed between launches, so reading continues where it stopped. */
class FeedStore(private val file: File, private val scope: CoroutineScope) {
    private val json = Json { ignoreUnknownKeys = true }
    private val writing = Mutex()
    var saved: SavedFeed? = null; private set

    suspend fun load() {
        saved = withContext(Dispatchers.IO) {
            try {
                if (file.exists()) json.decodeFromString<SavedFeed>(file.readText()) else null
            } catch (_: IOException) {
                null
            } catch (_: SerializationException) {
                null // From an older version of the app.
            }
        }
    }

    fun save(feed: SavedFeed) {
        saved = feed
        scope.launch {
            writing.withLock {
                val latest = saved ?: return@withLock
                withContext(Dispatchers.IO) {
                    try {
                        val next = File(file.path + ".new")
                        next.writeText(json.encodeToString(latest))
                        next.renameTo(file) // So a crash never leaves half a file.
                    } catch (_: IOException) {
                        // Out of space. The next launch starts from the top.
                    }
                }
            }
        }
    }

    /** For when the user picks a feed, which should then load afresh. */
    fun forget() { saved = null }
}

/** Drops posts far above the reader's place, so a long session doesn't make the file ever larger. */
fun List<PostView>.trimmedAround(topPost: Long, before: Int = 60, most: Int = 400): List<PostView> {
    val top = indexOfFirst { it.post.id == topPost }.coerceAtLeast(0)
    return drop(minOf((top - before).coerceAtLeast(0), (size - most).coerceAtLeast(0)))
}
