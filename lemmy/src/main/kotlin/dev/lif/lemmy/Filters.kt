package dev.lif.lemmy

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class FilterKind(val label: String) { Title("Title"), Community("Community"), Site("Website") }

/** Keeps posts out of the feeds. It only works on this device, and the server never hears of it. */
@Serializable
data class PostFilter(
    val kind: FilterKind,
    val text: String,
    /** The only community it works in, or empty for all of them. */
    val community: String = "",
) {
    /** As it is stored, so that a pasted link or `!name@server` works too. */
    fun cleaned() = PostFilter(
        kind,
        when (kind) {
            FilterKind.Title -> text.trim()
            FilterKind.Community -> cleanName(text)
            FilterKind.Site -> text.trim().lowercase().substringAfter("://").substringBefore('/').removePrefix("www.")
        },
        if (kind == FilterKind.Community) "" else cleanName(community),
    )

    /** [inCommunity] is true while looking at one community, which was then asked for by name. */
    fun hides(view: PostView, inCommunity: Boolean): Boolean {
        if (text.isEmpty()) return false
        if (kind == FilterKind.Community) return !inCommunity && view.community.isCalled(text)
        if (community.isNotEmpty() && !view.community.isCalled(community)) return false
        if (kind == FilterKind.Title) return view.post.name.contains(text, ignoreCase = true)
        val site = view.post.url?.toHttpUrlOrNull()?.host?.removePrefix("www.") ?: return false
        return site == text || site.endsWith(".$text")
    }
}

/** `name@server`, whichever server it is seen from. */
val Community.fullName: String get() = if (actorId.isEmpty()) name else "$name@${hostOf(actorId)}"

/** Without a server, [wanted] means communities of that name anywhere. */
private fun Community.isCalled(wanted: String) = wanted.equals(if ('@' in wanted) fullName else name, ignoreCase = true)

/** A community's name as typed, without what people put around it. */
internal fun cleanName(typed: String) = typed.filterNot { it.isWhitespace() }.removePrefix("!").removePrefix("/c/")
