package dev.lif.lemmy

import java.io.InputStream
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** A picture on the user's own server. The token is the only way to delete it again. */
@Serializable
data class UploadedImage(val url: String, val file: String, val deleteToken: String)

/** A picture to send. [size] is -1 when unknown. */
class ImageUpload(val name: String, val type: String, val size: Long, val open: () -> InputStream)

/** A post being written. Every part but the title and community can stay empty. */
@Serializable
data class PostForm(
    val community: String = "",
    val title: String = "",
    val url: String = "",
    val text: String = "",
    val nsfw: Boolean = false,
    /** The picture uploaded for [url]. */
    val image: UploadedImage? = null,
) {
    /** As it is sent: without stray spaces, and with a complete link. */
    fun cleaned() = copy(
        community = cleanName(community),
        title = title.trim(), url = completeLink(url) ?: url.trim(), text = text.trim(),
    )
}

enum class PostField { Title, Link, Community }

/** What has to change before a [PostForm.cleaned] form can be sent, or null. */
fun PostForm.problem(): Pair<PostField, String>? = when {
    title.length < 3 -> PostField.Title to "A title needs at least 3 characters"
    title.length > 200 -> PostField.Title to "A title can have at most 200 characters"
    url.isNotEmpty() && completeLink(url) == null -> PostField.Link to "This isn't a web address"
    community.isEmpty() -> PostField.Community to "Choose a community"
    else -> null
}

/** The part of the form that the server's answer is about, if it can be told. */
val LemmyException.field: PostField?
    get() = when {
        code == null -> null
        "community" in code -> PostField.Community
        "title" in code -> PostField.Title
        "url" in code -> PostField.Link
        else -> null
    }

/** [input] as a web address, with `https://` added if it was left out. Null if it can't be one. */
fun completeLink(input: String): String? {
    val link = input.trim().let { if ("://" in it) it else "https://$it" }
    return link.takeIf { url -> url.none { it.isWhitespace() } && url.toHttpUrlOrNull()?.let { '.' in it.host || it.host == "localhost" } == true }
}

/** The same content for another community, naming the original as Lemmy's website does. */
fun crosspost(post: Post): PostForm {
    val quoted = post.body?.trim().orEmpty().ifEmpty { null }?.lines()?.joinToString("\n") { "> $it".trimEnd() }
    return PostForm(
        title = post.name, url = post.url.orEmpty(), nsfw = post.nsfw,
        text = listOfNotNull("cross-posted from: ${post.apId}", quoted).joinToString("\n\n"),
    )
}

@Serializable
internal data class UploadResponse(val msg: String = "", val files: List<UploadedFile>? = null)

@Serializable
internal data class UploadedFile(val file: String, val deleteToken: String = "")

@Serializable
internal data class LinkResponse(val metadata: LinkMetadata = LinkMetadata())

@Serializable
internal data class LinkMetadata(val title: String? = null)

private val webLink = Regex("""https?://\S+""")

/** A post from what another app shared: usually a link, often with the page's title beside it or as the [subject]. */
fun sharedPost(shared: String, subject: String?): PostForm {
    val link = webLink.find(shared)?.value ?: return PostForm(title = titleFrom(subject), text = shared.trim())
    val rest = shared.replaceFirst(link, "").trim()
    val title = titleFrom(subject).ifEmpty { titleFrom(rest) }
    return PostForm(title = title, url = link, text = rest.takeIf { it != title }.orEmpty())
}

/** [text] if it could be a title, or nothing. */
private fun titleFrom(text: String?) = text?.trim()?.takeIf { '\n' !in it && it.length <= 200 }.orEmpty()
