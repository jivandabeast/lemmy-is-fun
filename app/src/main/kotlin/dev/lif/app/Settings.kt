package dev.lif.app

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.lif.lemmy.CommentSort
import dev.lif.lemmy.PostFilter
import dev.lif.lemmy.PostSort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

enum class ThemeMode(val label: String) { System("Follow system"), Light("Light"), Dark("Dark") }

enum class TextSize(val label: String, val scale: Float) {
    Small("Small", 0.88f), Medium("Medium", 1f), Large("Large", 1.12f), Larger("Larger", 1.26f), Huge("Huge", 1.45f)
}

/** What tapping a post in the list does. RIF showed the actions, with "comments" among them. */
enum class PostTap(val label: String) { Comments("Opens the comments"), Actions("Shows the actions, like RIF") }

/** What tapping a link to a community that the user's server doesn't have yet does. */
enum class UnknownCommunity(val label: String) { Fetch("Ask my server to fetch it"), Browser("Open its page in the browser") }

const val IN_APP = "app"
const val DEFAULT_BROWSER = "default"

data class Settings(
    val host: String? = null,
    /** Address of the account in use, or null when browsing as a guest. */
    val account: String? = null,
    /** Every server the user has added, including [host]. */
    val servers: List<String> = emptyList(),
    /** Servers outside [servers] whose communities Discover lists too. */
    val discoverServers: Set<String> = emptySet(),
    val theme: ThemeMode = ThemeMode.System,
    val blackBackground: Boolean = false,
    val textSize: TextSize = TextSize.Medium,
    val showNsfw: Boolean = false,
    /** [IN_APP], [DEFAULT_BROWSER], or the package name of a browser that can show a tab inside the app. */
    val browser: String = IN_APP,
    val unknownCommunity: UnknownCommunity = UnknownCommunity.Fetch,
    val postSort: PostSort = PostSort.Active,
    val commentSort: CommentSort = CommentSort.Hot,
    val postTap: PostTap = PostTap.Comments,
    val cards: Boolean = false,
    /** Lines of post text shown on a card; 0 hides it. */
    val cardTextLines: Int = 5,
    val formattingBar: Boolean = false,
    val mailCheck: MailCheck = MailCheck.Off,
    val filters: List<PostFilter> = emptyList(),
    /** False pauses all the filters without losing them. */
    val filtersOn: Boolean = true,
)

private val Context.store by preferencesDataStore("settings")

class SettingsStore(private val context: Context) {
    private val host = stringPreferencesKey("host")
    private val theme = stringPreferencesKey("theme")
    private val black = booleanPreferencesKey("black")
    private val textSize = stringPreferencesKey("text_size")
    private val nsfw = booleanPreferencesKey("nsfw")
    private val oldExternal = booleanPreferencesKey("external_browser")
    private val browser = stringPreferencesKey("browser")
    private val unknownCommunity = stringPreferencesKey("unknown_community")
    private val postSort = stringPreferencesKey("post_sort")
    private val commentSort = stringPreferencesKey("comment_sort")
    private val account = stringPreferencesKey("account")
    private val formatting = booleanPreferencesKey("formatting_bar")
    private val servers = stringPreferencesKey("servers")
    private val discoverServers = stringPreferencesKey("discover_servers")
    private val postTap = stringPreferencesKey("post_tap")
    private val cards = booleanPreferencesKey("cards")
    private val cardText = intPreferencesKey("card_text_lines")
    private val mailCheck = stringPreferencesKey("mail_check")
    private val filters = stringPreferencesKey("filters")
    private val filtersOn = booleanPreferencesKey("filters_on")
    private val visited = stringPreferencesKey("visited")

    val settings: Flow<Settings> = context.store.data.map(::read)

    private fun read(p: Preferences): Settings {
        val d = Settings()
        val host = p[host]
        return Settings(
            host = host,
            account = p[account],
            servers = (p[servers]?.split('\n').orEmpty().filter { it.isNotEmpty() } + listOfNotNull(host)).distinct(),
            discoverServers = p[discoverServers]?.split('\n').orEmpty().filter { it.isNotEmpty() }.toSet(),
            theme = enumOr(p[theme], d.theme),
            blackBackground = p[black] ?: d.blackBackground,
            textSize = enumOr(p[textSize], d.textSize),
            showNsfw = p[nsfw] ?: d.showNsfw,
            browser = p[browser] ?: if (p[oldExternal] == true) DEFAULT_BROWSER else d.browser,
            unknownCommunity = enumOr(p[unknownCommunity], d.unknownCommunity),
            postSort = enumOr(p[postSort], d.postSort),
            commentSort = enumOr(p[commentSort], d.commentSort),
            postTap = enumOr(p[postTap], d.postTap),
            cards = p[cards] ?: d.cards,
            cardTextLines = p[cardText] ?: d.cardTextLines,
            formattingBar = p[formatting] ?: d.formattingBar,
            mailCheck = enumOr(p[mailCheck], d.mailCheck),
            filters = p[filters]?.let(::readFilters) ?: d.filters,
            filtersOn = p[filtersOn] ?: d.filtersOn,
        )
    }

    /** Federated addresses of opened posts, so they stay marked when switching servers. */
    val visitedPosts: Flow<Set<String>> =
        context.store.data.map { p -> p[visited]?.split('\n')?.toSet().orEmpty() }

    suspend fun update(change: (Settings) -> Settings) {
        context.store.edit { p ->
            val next = change(read(p))
            next.host?.let { p[host] = it }
            p[theme] = next.theme.name
            p[black] = next.blackBackground
            p[textSize] = next.textSize.name
            p[nsfw] = next.showNsfw
            p[browser] = next.browser
            p[unknownCommunity] = next.unknownCommunity.name
            p[postSort] = next.postSort.name
            p[commentSort] = next.commentSort.name
            next.account.let { if (it == null) p.remove(account) else p[account] = it }
            p[formatting] = next.formattingBar
            p[servers] = next.servers.joinToString("\n")
            p[discoverServers] = next.discoverServers.joinToString("\n")
            p[postTap] = next.postTap.name
            p[cards] = next.cards
            p[cardText] = next.cardTextLines
            p[mailCheck] = next.mailCheck.name
            p[filters] = Json.encodeToString(next.filters)
            p[filtersOn] = next.filtersOn
        }
    }

    suspend fun markVisited(postAddress: String) {
        context.store.edit { p ->
            val list = p[visited]?.split('\n').orEmpty()
            if (list.lastOrNull() != postAddress) {
                p[visited] = (list - postAddress + postAddress).takeLast(MAX_VISITED).joinToString("\n")
            }
        }
    }

    private companion object {
        const val MAX_VISITED = 2000
    }
}

private fun readFilters(stored: String): List<PostFilter> = try {
    Json.decodeFromString(stored)
} catch (_: SerializationException) {
    emptyList()
}

private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default
