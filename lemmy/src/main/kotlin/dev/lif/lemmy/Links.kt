package dev.lif.lemmy

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Where tapping a link should go. */
sealed interface LinkTarget {
    data class Image(val url: String) : LinkTarget
    data class Video(val url: String) : LinkTarget
    data class CommunityPage(val name: String) : LinkTarget
    /** [name] includes the server unless it is the one being browsed. */
    data class PersonPage(val name: String) : LinkTarget
    data class PostPage(val id: Long) : LinkTarget
    data class Web(val url: String) : LinkTarget
}

private val imageTypes = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "bmp")
private val videoTypes = setOf("mp4", "webm", "m3u8", "mov", "m4v")
private val actorName = Regex("[!@]?([A-Za-z0-9_-]+)(?:@([A-Za-z0-9.:-]+))?")

/** Big sites that use the same `/c/name` or `/u/name` addresses for something else. */
private val notLemmy = setOf("youtube.com", "reddit.com", "patreon.com", "tiktok.com")

/** Returns null for anything that isn't a web or Lemmy link. */
fun resolveLink(link: String, currentHost: String, contentType: String? = null): LinkTarget? {
    val raw = link.trim()
    if (raw.startsWith("!") && '@' in raw) return actor(raw, currentHost, currentHost)?.let(LinkTarget::CommunityPage)
    if (raw.startsWith("@") && '@' in raw.drop(1)) return actor(raw, currentHost, currentHost)?.let(LinkTarget::PersonPage)

    val url = (if (raw.startsWith("/") && !raw.startsWith("//")) "https://$currentHost$raw" else raw)
        .toHttpUrlOrNull() ?: return null
    val segments = url.pathSegments.filter { it.isNotEmpty() }
    val extension = segments.lastOrNull()?.substringAfterLast('.', "")?.lowercase().orEmpty()

    return when {
        contentType?.startsWith("image/") == true && contentType != "image/svg+xml" -> LinkTarget.Image(url.toString())
        contentType?.startsWith("video/") == true -> LinkTarget.Video(url.toString())
        extension == "gifv" && url.host.endsWith("imgur.com") ->
            LinkTarget.Video(url.toString().replace(".gifv", ".mp4"))
        extension in imageTypes -> LinkTarget.Image(url.toString())
        extension in videoTypes -> LinkTarget.Video(url.toString())
        notLemmy.any { url.host == it || url.host.endsWith(".$it") } -> null
        segments.size == 2 && segments[0] == "c" -> actor(segments[1], url.host, currentHost)?.let(LinkTarget::CommunityPage)
        segments.size == 2 && segments[0] == "u" -> actor(segments[1], url.host, currentHost)?.let(LinkTarget::PersonPage)
        // Post ids only mean something on the server that issued them.
        segments.size == 2 && segments[0] == "post" && url.host == currentHost ->
            segments[1].toLongOrNull()?.let(LinkTarget::PostPage)
        else -> null
    } ?: LinkTarget.Web(url.toString())
}

/** `name` on the current server, `name@host` elsewhere. */
private fun actor(text: String, linkHost: String, currentHost: String): String? {
    val (name, explicitHost) = actorName.matchEntire(text)?.destructured ?: return null
    val host = explicitHost.ifEmpty { linkHost }
    return if (host == currentHost) name else "$name@$host"
}

fun PostView.linkTarget(currentHost: String): LinkTarget? =
    post.url?.let { resolveLink(it, currentHost, post.urlContentType) }
