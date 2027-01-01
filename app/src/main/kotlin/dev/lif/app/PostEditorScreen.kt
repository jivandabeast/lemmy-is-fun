package dev.lif.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.lif.lemmy.ImageUpload
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.LinkTarget
import dev.lif.lemmy.PostField
import dev.lif.lemmy.PostForm
import dev.lif.lemmy.UploadedImage
import dev.lif.lemmy.address
import dev.lif.lemmy.completeLink
import dev.lif.lemmy.field
import dev.lif.lemmy.problem
import dev.lif.lemmy.resolveLink
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

enum class PostEditorKind { New, Crosspost, Edit }

private val formSaver = Saver<PostForm, String>({ Json.encodeToString(it) }, { Json.decodeFromString<PostForm>(it) })

/** Writes, crossposts or edits a post. [onClose] gets the id of a post that was just created. */
@OptIn(FlowPreview::class)
@Composable
fun PostEditorScreen(app: LifApp, session: Session, settings: Settings, route: PostEditorRoute, onClose: (created: Long?) -> Unit) {
    val kind = PostEditorKind.valueOf(route.kind)
    val editing = kind == PostEditorKind.Edit
    val me = session.account?.address.orEmpty()
    // There is one draft for new posts, wherever it was started, so it can't get lost in another community.
    val draftKey = "$me post ${route.kind} ${route.postId}"
    val start = rememberSaveable(saver = formSaver) { session.editorPost ?: PostForm() }
    // The text is kept apart, because formatting needs to know where the cursor is.
    var form by rememberSaveable(stateSaver = formSaver) { mutableStateOf(start) }
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(start.text)) }
    var ready by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Pair<PostField?, String>?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var sidebar by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val whole = form.copy(text = text.text)
    val changed = whole != start
    val picture = rememberPicturePicker(app, session, onError = { problem = PostField.Link to it }) { image ->
        problem = null
        form = form.copy(url = image.url, image = image)
    }
    val busy = sending || picture.uploading

    LaunchedEffect(Unit) {
        if (!ready) {
            app.drafts.get(draftKey)?.let { saved ->
                try {
                    form = Json.decodeFromString<PostForm>(saved)
                    text = TextFieldValue(form.text, TextRange(form.text.length))
                    app.toast("Restored your draft")
                } catch (_: SerializationException) {
                    app.drafts.remove(draftKey) // From another version of the app.
                }
            }
            ready = true
        }
        snapshotFlow { form.copy(text = text.text) }.drop(1).debounce(600).collect {
            if (!sending) if (it != start) app.drafts.put(draftKey, Json.encodeToString(it)) else app.drafts.remove(draftKey)
        }
    }

    fun close(keepDraft: Boolean) {
        val unsent = whole
        session.scope.launch {
            if (keepDraft) app.drafts.put(draftKey, Json.encodeToString(unsent)) else {
                app.drafts.remove(draftKey)
                unsent.image?.let { session.discard(it) }
            }
        }
        onClose(null)
    }

    fun leave() {
        if (!sending) if (changed) leaving = true else close(keepDraft = false)
    }

    fun send() {
        if (busy) return
        val ready = whole.cleaned()
        problem = ready.problem()
        if (problem != null) return
        sending = true
        session.scope.launch {
            try {
                val sent = if (editing) session.api.editPost(route.postId, ready).also { session.posts.update(it) }
                else session.api.createPost(communityId(session, ready.community), ready)
                app.drafts.remove(draftKey)
                app.toast(if (editing) "Saved" else "Posted")
                onClose(sent.post.id.takeIf { !editing })
            } catch (e: LemmyException) {
                app.drafts.put(draftKey, Json.encodeToString(whole))
                if (e.isLoginRefused) session.expired = true
                problem = e.field to "${e.message}. Your post is saved as a draft."
                sending = false
            }
        }
    }

    BackHandler { leave() }

    fun errorFor(field: PostField) = problem?.takeIf { it.first == field }?.second

    Scaffold(
        topBar = {
            AppBar(
                when (kind) { PostEditorKind.New -> "New post"; PostEditorKind.Crosspost -> "Crosspost"; PostEditorKind.Edit -> "Edit post" },
                if (editing) "in ${start.community}, as $me" else "as $me", onNav = ::leave,
            ) {
                CompactButton("format", enabled = !sending) {
                    scope.launch { app.settings.update { it.copy(formattingBar = !it.formattingBar) } }
                }
                CompactButton(
                    if (sending) "sending…" else if (editing) "save" else "post",
                    enabled = ready && changed && !busy, onClick = ::send,
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp, 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                problem?.let { (field, message) -> if (field == null || (editing && field == PostField.Community)) Text(message, color = MaterialTheme.colorScheme.error) }
                if (!editing) CommunityField(session, form.community, errorFor(PostField.Community), !sending, onRules = { sidebar = true }) {
                    form = form.copy(community = it)
                }
                OutlinedTextField(
                    form.title, { form = form.copy(title = it.replace('\n', ' ')) }, Modifier.fillMaxWidth(),
                    label = { Text("Title") }, enabled = !sending, isError = errorFor(PostField.Title) != null,
                    supportingText = errorFor(PostField.Title)?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                LinkField(session, form, errorFor(PostField.Link), picture, !sending, onTitle = { form = form.copy(title = it) }) { url ->
                    // A picture that is no longer linked would stay on the server with no way to remove it.
                    form.image?.let { session.scope.launch { session.discard(it) } }
                    form = form.copy(url = url, image = null)
                }
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Text") }, minLines = 8, enabled = !sending,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Toggle("NSFW", null, form.nsfw) { if (!sending) form = form.copy(nsfw = it) }
            }
            if (settings.formattingBar) FormattingBar(text) { text = it }
        }
    }

    if (leaving) Dialog({ leaving = false }, "Keep draft", { close(keepDraft = true) }, cancel = "Keep writing") {
        Column {
            Text("You haven't sent this. Keep it as a draft for next time?")
            CompactButton("discard it") { close(keepDraft = false) }
        }
    }
    if (sidebar) SidebarSheet(whole.cleaned().community) { sidebar = false }
}

/** Takes a picture that won't be used off the server. Nothing depends on it, so failing is fine. */
private suspend fun Session.discard(image: UploadedImage) {
    try {
        api.deleteImage(image)
    } catch (_: LemmyException) {
    }
}

private suspend fun communityId(session: Session, name: String): Long = try {
    session.subscriptions.firstOrNull { it.address == name }?.id ?: session.api.community(name).communityView.community.id
} catch (e: LemmyException) {
    // The code points to the community field also when the server only said "not found".
    throw if (e.isMissing) LemmyException("${session.host} couldn't find $name", e, code = "couldnt_find_community") else e
}

/** The community to post in, with suggestions while typing. */
@Composable
private fun CommunityField(
    session: Session, community: String, error: String?, enabled: Boolean, onRules: () -> Unit, onChange: (String) -> Unit,
) {
    val model = viewModel(key = "post communities") { CommunityListModel(session) }
    val focus = LocalFocusManager.current
    var typing by remember { mutableStateOf(false) }
    Column {
        OutlinedTextField(
            community, { onChange(it); model.search(it) },
            Modifier.fillMaxWidth().onFocusChanged {
                if (it.isFocused && !typing) model.search(community)
                typing = it.isFocused
            },
            label = { Text("Community") }, singleLine = true, enabled = enabled,
            isError = error != null, supportingText = error?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        )
        if (typing) {
            val term = community.trim()
            val mine = session.subscriptions.filter { it.name.contains(term, true) || it.title.contains(term, true) }.map { it.address }
            (mine + model.results.map { it.community.address }).distinct().filter { it != term }.take(6).forEach { name ->
                Text(name, Modifier.fillMaxWidth().clickable { onChange(name); focus.clearFocus() }.padding(16.dp, 10.dp))
            }
        } else if (community.isNotBlank()) CompactButton("community rules", onClick = onRules)
    }
}

@Composable
private fun LinkField(
    session: Session, form: PostForm, error: String?, picture: PicturePicker, enabled: Boolean,
    onTitle: (String) -> Unit, onChange: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    val link = completeLink(form.url)
    Column {
        if (form.image == null) OutlinedTextField(
            form.url, { onChange(it) }, Modifier.fillMaxWidth(), label = { Text("Link, if any") }, singleLine = true,
            enabled = enabled && !picture.uploading, isError = error != null, supportingText = error?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        )
        if (picture.uploading) Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator({ picture.progress }, Modifier.weight(1f))
            CompactButton("cancel", onClick = picture.cancel)
        } else if (form.image != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Your picture", Modifier.weight(1f))
            CompactButton("remove picture", enabled = enabled) { onChange("") }
        } else Row {
            CompactButton("add a picture", enabled = enabled, onClick = picture.pick)
            CompactButton(if (asking) "asking…" else "suggest a title", enabled = enabled && !asking && link != null) {
                asking = true
                scope.launch {
                    try {
                        session.api.linkTitle(link.orEmpty())?.let(onTitle) ?: context.toast("That page has no title")
                    } catch (e: LemmyException) {
                        context.toast(e.message.orEmpty())
                    }
                    asking = false
                }
            }
        }
        if (link != null && !picture.uploading && resolveLink(link, session.host, null) is LinkTarget.Image) AsyncImage(
            sizedImage(link, 1080), "Preview of the picture", Modifier.fillMaxWidth().heightIn(max = 240.dp).padding(vertical = 4.dp),
            contentScale = ContentScale.Fit,
        )
    }
}

private class PicturePicker(val uploading: Boolean, val progress: Float, val pick: () -> Unit, val cancel: () -> Unit)

/** Lets the user choose a picture and uploads it to their own server. */
@Composable
private fun rememberPicturePicker(app: LifApp, session: Session, onError: (String) -> Unit, onDone: (UploadedImage) -> Unit): PicturePicker {
    val scope = rememberCoroutineScope()
    var progress by remember { mutableFloatStateOf(0f) }
    var job by remember { mutableStateOf<Job?>(null) }
    var large by remember { mutableStateOf<Pair<Uri, ImageUpload>?>(null) }

    fun upload(prepare: suspend () -> ImageUpload) {
        progress = 0f
        job = scope.launch {
            try {
                onDone(session.api.uploadImage(prepare()) { progress = it })
            } catch (e: LemmyException) {
                if (e.isLoginRefused) session.expired = true
                onError(e.message.orEmpty())
            } catch (_: IOException) {
                onError("Couldn't read that picture")
            } finally {
                job = null
            }
        }
    }

    val launcher = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val image = app.imageAt(uri)
        // Shrinking would stop a GIF from moving.
        if (Build.VERSION.SDK_INT >= 28 && image.size > LARGE && image.type != "image/gif") large = uri to image else upload { image }
    }
    large?.let { (uri, image) ->
        Dialog({ large = null }, "Shrink it", {
            large = null
            upload { if (Build.VERSION.SDK_INT >= 28) app.shrink(uri) else image }
        }) {
            Column {
                Text("This picture is ${image.size / 1_000_000} MB, which some servers refuse. Make it smaller first?")
                CompactButton("send it as it is") { large = null; upload { image } }
            }
        }
    }
    return PicturePicker(
        job != null, progress, pick = { launcher.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
        cancel = { job?.cancel() },
    )
}

private const val LARGE = 4_000_000L
private const val SHRUNK_SIDE = 2560

private fun Context.imageAt(uri: Uri): ImageUpload {
    val type = contentResolver.getType(uri) ?: "image/jpeg"
    val size = contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
        ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null } ?: -1L
    // The real file name can say more than the user means to share.
    return ImageUpload("picture.${type.substringAfter('/')}", type, size) {
        contentResolver.openInputStream(uri) ?: throw IOException("No content")
    }
}

@androidx.annotation.RequiresApi(28)
private suspend fun Context.shrink(uri: Uri): ImageUpload = withContext(Dispatchers.Default) {
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val side = maxOf(info.size.width, info.size.height)
        if (side > SHRUNK_SIDE) decoder.setTargetSize(
            (info.size.width.toLong() * SHRUNK_SIDE / side).toInt().coerceAtLeast(1),
            (info.size.height.toLong() * SHRUNK_SIDE / side).toInt().coerceAtLeast(1),
        )
    }
    val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    bitmap.recycle()
    ImageUpload("picture.jpeg", "image/jpeg", bytes.size.toLong()) { bytes.inputStream() }
}
