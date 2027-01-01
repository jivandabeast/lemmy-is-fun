package dev.lif.lemmy

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink

/** [code] is Lemmy's own name for the error, when it sent one. */
class LemmyException(message: String, cause: Throwable? = null, val code: String? = null) : IOException(message, cause) {
    /** The login was refused: a wrong password, or a session that has ended. */
    val isLoginRefused get() = code == "incorrect_login" || code == "not_logged_in"

    /** The server answered that it doesn't have what was asked for. */
    val isMissing get() = code == "couldnt_find_community" || code == "not_found" || code == "unknown"
}

/** What the UI needs from a server. A v4 client can implement this later. */
interface LemmyApi {
    suspend fun site(): SiteResponse
    suspend fun posts(
        listing: Listing, community: String?, sort: PostSort, cursor: String?, showNsfw: Boolean, savedOnly: Boolean = false,
    ): PostsResponse
    suspend fun post(id: Long): PostView
    suspend fun comments(postId: Long, parentId: Long?, sort: CommentSort): List<CommentView>
    suspend fun popularCommunities(showNsfw: Boolean): List<CommunityView>
    /** Communities that live on this server. */
    suspend fun localCommunities(sort: CommunitySort, page: Int, showNsfw: Boolean): List<CommunityView>
    suspend fun community(name: String): CommunityResponse
    suspend fun searchCommunities(query: String): List<CommunityView>
    suspend fun searchPosts(query: String, community: String?, sort: PostSort, page: Int): List<PostView>

    /** [name] is `name` or `name@host`. With [savedOnly], the lists hold what the logged-in user saved instead. */
    suspend fun person(name: String, sort: PostSort, page: Int, savedOnly: Boolean): PersonResponse

    /** Returns the token that identifies this login from then on. */
    suspend fun login(name: String, password: String, totp: String?): String
    suspend fun logout()

    // The rest needs a login. Votes are 1, 0 or -1.
    suspend fun votePost(id: Long, vote: Int): PostView
    suspend fun savePost(id: Long, save: Boolean): PostView
    suspend fun hidePost(id: Long, hide: Boolean)
    suspend fun markPostRead(id: Long)
    /** Takes a [PostForm.cleaned] form. Its community is replaced by [communityId]. */
    suspend fun createPost(communityId: Long, form: PostForm): PostView
    /** Changes everything but the community, which is fixed once a post exists. */
    suspend fun editPost(id: Long, form: PostForm): PostView
    /** The title of the page at [url], if it has one. */
    suspend fun linkTitle(url: String): String?
    /** [onProgress] gets the part sent so far, from 0 to 1, on any thread. */
    suspend fun uploadImage(image: ImageUpload, onProgress: (Float) -> Unit): UploadedImage
    suspend fun deleteImage(image: UploadedImage)
    suspend fun deletePost(id: Long, delete: Boolean): PostView
    suspend fun reportPost(id: Long, reason: String)
    suspend fun voteComment(id: Long, vote: Int): CommentView
    suspend fun saveComment(id: Long, save: Boolean): CommentView
    suspend fun createComment(postId: Long, parentId: Long?, content: String): CommentView
    suspend fun editComment(id: Long, content: String): CommentView
    suspend fun deleteComment(id: Long, delete: Boolean): CommentView
    suspend fun reportComment(id: Long, reason: String)
    suspend fun subscribe(communityId: Long, on: Boolean): CommunityView
    suspend fun blockPerson(id: Long, block: Boolean)
    suspend fun blockCommunity(id: Long, block: Boolean)

    suspend fun votedPosts(up: Boolean, sort: PostSort, page: Int): List<PostView>
    suspend fun votedComments(up: Boolean, sort: ProfileSort, page: Int): List<CommentView>

    suspend fun replies(unreadOnly: Boolean, page: Int): List<InboxItem>
    suspend fun mentions(unreadOnly: Boolean, page: Int): List<InboxItem>
    suspend fun messages(unreadOnly: Boolean, page: Int): List<InboxItem>
    suspend fun unreadCount(): UnreadCount
    suspend fun markRead(item: InboxItem, read: Boolean)
    suspend fun markAllRead()
    suspend fun sendMessage(personId: Long, content: String): MessageView
}

class LemmyV3Client(
    private val base: HttpUrl, private val http: OkHttpClient, private val token: String? = null,
) : LemmyApi {

    override suspend fun site(): SiteResponse = get("site")

    override suspend fun posts(
        listing: Listing, community: String?, sort: PostSort, cursor: String?, showNsfw: Boolean, savedOnly: Boolean,
    ): PostsResponse = get(
        "post/list",
        "type_" to listing.name,
        "community_name" to community,
        "sort" to sort.name,
        "limit" to PAGE_SIZE,
        "show_nsfw" to showNsfw,
        "page_cursor" to cursor,
        "saved_only" to savedOnly.takeIf { it },
    )

    override suspend fun post(id: Long): PostView = get<PostResponse>("post", "id" to id).postView

    override suspend fun comments(postId: Long, parentId: Long?, sort: CommentSort): List<CommentView> =
        get<CommentsResponse>(
            "comment/list",
            "type_" to Listing.All.name,
            "post_id" to postId,
            "parent_id" to parentId,
            "sort" to sort.name,
            "max_depth" to COMMENT_DEPTH,
            "limit" to PAGE_SIZE,
        ).comments

    override suspend fun popularCommunities(showNsfw: Boolean): List<CommunityView> =
        get<CommunitiesResponse>(
            "community/list",
            "type_" to Listing.All.name,
            "sort" to PostSort.TopMonth.name,
            "limit" to 50,
            "show_nsfw" to showNsfw,
        ).communities

    override suspend fun localCommunities(sort: CommunitySort, page: Int, showNsfw: Boolean): List<CommunityView> =
        get<CommunitiesResponse>(
            "community/list",
            "type_" to Listing.Local.name,
            "sort" to sort.api.name,
            "page" to page,
            "limit" to CommunityPager.PAGE_SIZE,
            "show_nsfw" to showNsfw,
        ).communities

    override suspend fun community(name: String): CommunityResponse = get("community", "name" to name)

    override suspend fun searchCommunities(query: String): List<CommunityView> =
        get<SearchResponse>(
            "search",
            "q" to query,
            "type_" to "Communities",
            "listing_type" to Listing.All.name,
            "sort" to PostSort.TopAll.name,
            "limit" to 30,
        ).communities

    override suspend fun searchPosts(query: String, community: String?, sort: PostSort, page: Int): List<PostView> =
        get<SearchResponse>(
            "search",
            "q" to query,
            "type_" to "Posts",
            "listing_type" to Listing.All.name,
            "community_name" to community,
            "sort" to sort.name,
            "page" to page,
            "limit" to PAGE_SIZE,
        ).posts

    override suspend fun person(name: String, sort: PostSort, page: Int, savedOnly: Boolean): PersonResponse =
        get("user", "username" to name, "sort" to sort.name, "page" to page, "limit" to PAGE_SIZE, "saved_only" to savedOnly.takeIf { it })

    override suspend fun votedPosts(up: Boolean, sort: PostSort, page: Int): List<PostView> =
        get<PostsResponse>(
            "post/list", "type_" to Listing.All.name, "sort" to sort.name, "page" to page, "limit" to PAGE_SIZE,
            (if (up) "liked_only" else "disliked_only") to true, "show_nsfw" to true, "show_read" to true,
        ).posts

    override suspend fun votedComments(up: Boolean, sort: ProfileSort, page: Int): List<CommentView> =
        get<CommentsResponse>(
            "comment/list", "type_" to Listing.All.name, "sort" to sort.name, "page" to page, "limit" to PAGE_SIZE,
            (if (up) "liked_only" else "disliked_only") to true,
        ).comments

    override suspend fun login(name: String, password: String, totp: String?): String {
        val reply = send<LoginResponse>(
            "POST", "user/login", "username_or_email" to name, "password" to password, "totp_2fa_token" to totp,
        )
        return reply.jwt ?: throw LemmyException(
            when {
                reply.verifyEmailSent -> "Confirm your email address first, using the link ${base.host} sent you"
                reply.registrationCreated -> "${base.host} hasn't approved this account yet"
                else -> "${base.host} didn't complete the login"
            },
        )
    }

    override suspend fun logout() = act("POST", "user/logout")

    override suspend fun votePost(id: Long, vote: Int): PostView =
        send<PostResponse>("POST", "post/like", "post_id" to id, "score" to vote).postView

    override suspend fun savePost(id: Long, save: Boolean): PostView =
        send<PostResponse>("PUT", "post/save", "post_id" to id, "save" to save).postView

    override suspend fun hidePost(id: Long, hide: Boolean) =
        act("POST", "post/hide", "post_ids" to listOf(id), "hide" to hide)

    override suspend fun markPostRead(id: Long) =
        act("POST", "post/mark_as_read", "post_ids" to listOf(id), "read" to true)

    override suspend fun createPost(communityId: Long, form: PostForm): PostView = send<PostResponse>(
        "POST", "post", "community_id" to communityId, "name" to form.title, "url" to form.url.ifEmpty { null },
        "body" to form.text.ifEmpty { null }, "nsfw" to form.nsfw,
    ).postView

    // An empty link or text takes away the old one, while a missing field would keep it.
    override suspend fun editPost(id: Long, form: PostForm): PostView = send<PostResponse>(
        "PUT", "post", "post_id" to id, "name" to form.title, "url" to form.url, "body" to form.text, "nsfw" to form.nsfw,
    ).postView

    override suspend fun linkTitle(url: String): String? =
        get<LinkResponse>("post/site_metadata", "url" to url).metadata.title?.trim()?.ifEmpty { null }

    override suspend fun uploadImage(image: ImageUpload, onProgress: (Float) -> Unit): UploadedImage {
        val content = object : RequestBody() {
            override fun contentType() = image.type.toMediaType()
            override fun contentLength() = image.size
            override fun writeTo(sink: BufferedSink) {
                image.open().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var sent = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        sink.write(buffer, 0, count)
                        sent += count
                        if (image.size > 0) onProgress((sent.toFloat() / image.size).coerceAtMost(1f))
                    }
                }
            }
        }
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("images[]", image.name, content).build()
        val request = authorized(Request.Builder().url(base.newBuilder().addPathSegments("pictrs/image").build()).post(form))
        // A large picture on a slow connection takes longer than other calls may.
        val patient = http.newBuilder().callTimeout(10, TimeUnit.MINUTES).writeTimeout(1, TimeUnit.MINUTES).readTimeout(2, TimeUnit.MINUTES).build()
        val answer = read<UploadResponse>(
            patient.newCall(request.build()).awaitBody { code, body ->
                if (code == 413) LemmyException("This picture is too large for ${base.host}") else error(code, body)
            },
        )
        val file = answer.files?.firstOrNull() ?: throw LemmyException("${base.host} didn't take the picture: ${answer.msg}")
        return UploadedImage(base.newBuilder().addPathSegments("pictrs/image/${file.file}").build().toString(), file.file, file.deleteToken)
    }

    override suspend fun deleteImage(image: UploadedImage) {
        val url = base.newBuilder().addPathSegments("pictrs/image/delete/${image.deleteToken}/${image.file}").build()
        http.newCall(authorized(Request.Builder().url(url)).build()).awaitBody(::error)
    }

    override suspend fun deletePost(id: Long, delete: Boolean): PostView =
        send<PostResponse>("POST", "post/delete", "post_id" to id, "deleted" to delete).postView

    override suspend fun reportPost(id: Long, reason: String) =
        act("POST", "post/report", "post_id" to id, "reason" to reason)

    override suspend fun voteComment(id: Long, vote: Int): CommentView =
        send<CommentResponse>("POST", "comment/like", "comment_id" to id, "score" to vote).commentView

    override suspend fun saveComment(id: Long, save: Boolean): CommentView =
        send<CommentResponse>("PUT", "comment/save", "comment_id" to id, "save" to save).commentView

    override suspend fun createComment(postId: Long, parentId: Long?, content: String): CommentView =
        send<CommentResponse>("POST", "comment", "post_id" to postId, "parent_id" to parentId, "content" to content).commentView

    override suspend fun editComment(id: Long, content: String): CommentView =
        send<CommentResponse>("PUT", "comment", "comment_id" to id, "content" to content).commentView

    override suspend fun deleteComment(id: Long, delete: Boolean): CommentView =
        send<CommentResponse>("POST", "comment/delete", "comment_id" to id, "deleted" to delete).commentView

    override suspend fun reportComment(id: Long, reason: String) =
        act("POST", "comment/report", "comment_id" to id, "reason" to reason)

    override suspend fun subscribe(communityId: Long, on: Boolean): CommunityView =
        send<CommunityResponse>("POST", "community/follow", "community_id" to communityId, "follow" to on).communityView

    override suspend fun blockPerson(id: Long, block: Boolean) =
        act("POST", "user/block", "person_id" to id, "block" to block)

    override suspend fun blockCommunity(id: Long, block: Boolean) =
        act("POST", "community/block", "community_id" to id, "block" to block)

    override suspend fun replies(unreadOnly: Boolean, page: Int): List<InboxItem> =
        get<RepliesResponse>("user/replies", "sort" to "New", "unread_only" to unreadOnly, "page" to page, "limit" to PAGE_SIZE)
            .replies.map {
                val view = CommentView(it.comment, it.creator, it.counts, myVote = it.myVote, saved = it.saved, post = it.post, community = it.community)
                InboxItem.OnComment(it.commentReply.id, mention = false, view, it.commentReply.read)
            }

    override suspend fun mentions(unreadOnly: Boolean, page: Int): List<InboxItem> =
        get<MentionsResponse>("user/mention", "sort" to "New", "unread_only" to unreadOnly, "page" to page, "limit" to PAGE_SIZE)
            .mentions.map {
                val view = CommentView(it.comment, it.creator, it.counts, myVote = it.myVote, saved = it.saved, post = it.post, community = it.community)
                InboxItem.OnComment(it.personMention.id, mention = true, view, it.personMention.read)
            }

    override suspend fun messages(unreadOnly: Boolean, page: Int): List<InboxItem> =
        get<MessagesResponse>("private_message/list", "unread_only" to unreadOnly, "page" to page, "limit" to PAGE_SIZE)
            .privateMessages.map { InboxItem.Message(it, it.privateMessage.read) }

    override suspend fun unreadCount(): UnreadCount = get("user/unread_count")

    override suspend fun markRead(item: InboxItem, read: Boolean) = when (item) {
        is InboxItem.Message ->
            act("POST", "private_message/mark_as_read", "private_message_id" to item.view.privateMessage.id, "read" to read)
        is InboxItem.OnComment ->
            if (item.mention) act("POST", "user/mention/mark_as_read", "person_mention_id" to item.id, "read" to read)
            else act("POST", "comment/mark_as_read", "comment_reply_id" to item.id, "read" to read)
    }

    override suspend fun markAllRead() = act("POST", "user/mark_all_as_read")

    override suspend fun sendMessage(personId: Long, content: String): MessageView =
        send<MessageResponse>("POST", "private_message", "recipient_id" to personId, "content" to content).privateMessageView

    private suspend inline fun <reified T> get(path: String, vararg query: Pair<String, Any?>): T =
        read(fetch(path) { url -> query.forEach { (key, value) -> if (value != null) url.addQueryParameter(key, value.toString()) }; get() })

    private suspend inline fun <reified T> send(method: String, path: String, vararg fields: Pair<String, Any?>): T =
        read(fetch(path) { method(method, body(fields)) })

    /** For calls whose answer holds nothing worth reading. */
    private suspend fun act(method: String, path: String, vararg fields: Pair<String, Any?>) {
        fetch(path) { method(method, body(fields)) }
    }

    private fun body(fields: Array<out Pair<String, Any?>>): RequestBody = JsonObject(
        fields.filter { it.second != null }.associate { (key, value) ->
            key to when (value) {
                is Number -> JsonPrimitive(value)
                is Boolean -> JsonPrimitive(value)
                is List<*> -> JsonArray(value.map { JsonPrimitive(it as Number) })
                else -> JsonPrimitive(value.toString())
            }
        },
    ).toString().toRequestBody("application/json".toMediaType())

    private suspend inline fun <reified T> read(body: String): T = withContext(Dispatchers.Default) {
        try {
            json.decodeFromString<T>(body)
        } catch (e: SerializationException) {
            throw LemmyException("${base.host} sent a reply this app can't read. Is it a Lemmy server?", e)
        }
    }

    private suspend fun fetch(path: String, build: Request.Builder.(HttpUrl.Builder) -> Request.Builder): String {
        val url = base.newBuilder().addPathSegments("api/v3/$path")
        val request = Request.Builder().url(base).build(url).url(url.build()).header("Accept", "application/json")
        return http.newCall(authorized(request).build()).awaitBody(::error)
    }

    private fun authorized(request: Request.Builder): Request.Builder {
        if (token == null) return request
        // The shared cache doesn't know who is asking, so personal answers must stay out of it.
        return request.header("Authorization", "Bearer $token").cacheControl(CacheControl.Builder().noCache().noStore().build())
    }

    private fun error(code: Int, body: String): LemmyException {
        val reason = Regex("\"error\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        val message = when {
            reason == "rate_limit_error" -> "${base.host} is limiting how often you can do that. Try again in a while"
            reason != null && reason != "unknown" -> "${base.host}: ${reason.replace('_', ' ')}"
            code == 429 -> "${base.host} is limiting requests. Try again shortly."
            else -> "${base.host} returned an error ($code)"
        }
        return LemmyException(message, code = reason)
    }

    companion object {
        const val PAGE_SIZE = 25
        const val COMMENT_DEPTH = 8

        @OptIn(ExperimentalSerializationApi::class)
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            namingStrategy = JsonNamingStrategy.SnakeCase
        }

        /**
         * Accepts `lemmy.world`, `https://lemmy.world/c/all` and similar. Null if it isn't a usable address.
         * With [allowLocal], also accepts `localhost:8536`, for a test server on the developer's computer.
         */
        fun parseHost(input: String, allowLocal: Boolean = false): String? {
            val host = input.trim().substringAfter("://").substringBefore('/').lowercase()
            if (allowLocal && localServer.matches(host)) return host
            if ('.' !in host || '@' in host) return null
            return "https://$host/".toHttpUrlOrNull()?.takeIf { it.host == host }?.host
        }

        private val localServer = Regex("""localhost:\d{2,5}""")

        /** Always HTTPS, except for a test server on this device. */
        fun forHost(host: String, http: OkHttpClient, token: String? = null): LemmyApi {
            val scheme = if (localServer.matches(host)) "http" else "https"
            return LemmyV3Client("$scheme://$host/".toHttpUrl(), http, token)
        }
    }
}

/** Reads the whole body off the main thread and cancels the call along with the coroutine. */
private suspend fun Call.awaitBody(error: (Int, String) -> LemmyException): String =
    suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(LemmyException("Can't reach ${call.request().url.host}", e))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        val body = it.body.string()
                        if (!it.isSuccessful) throw error(it.code, body)
                        body
                    }
                }
                if (cont.isActive) result.fold(cont::resume, cont::resumeWithException)
            }
        })
    }
