package dev.lif.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.lif.lemmy.LemmyException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

enum class EditorKind { Reply, EditComment, EditPost, Message }

/** Writes a reply, an edit or a private message. Unsent text is kept as a draft. */
@OptIn(FlowPreview::class)
@Composable
fun EditorScreen(app: LifApp, session: Session, settings: Settings, route: EditorRoute, onClose: () -> Unit) {
    val kind = EditorKind.valueOf(route.kind)
    val editing = kind == EditorKind.EditComment || kind == EditorKind.EditPost
    val me = session.account?.address.orEmpty()
    val draftKey = "$me ${route.kind} ${route.postId} ${route.targetId}"
    // The original when editing, or what is being answered. It comes from memory, so it's gone if Android restarted the app.
    val source = rememberSaveable { session.editorText.orEmpty() }
    val original = if (editing) source else ""
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(original, TextRange(original.length))) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    var ready by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val changed = text.text != original && text.text.isNotBlank()

    LaunchedEffect(Unit) {
        if (!ready) {
            app.drafts.get(draftKey)?.let {
                text = TextFieldValue(it, TextRange(it.length))
                app.toast("Restored your draft")
            }
            ready = true
        }
        focus.requestFocus()
        snapshotFlow { text.text }.drop(1).debounce(600).collect {
            if (!sending) if (it.isNotBlank() && it != original) app.drafts.put(draftKey, it) else app.drafts.remove(draftKey)
        }
    }

    fun close(keepDraft: Boolean) {
        val unsent = text.text
        session.scope.launch { if (keepDraft) app.drafts.put(draftKey, unsent) else app.drafts.remove(draftKey) }
        onClose()
    }

    fun send() {
        if (sending || !changed) return
        val content = text.text.trim()
        sending = true
        error = null
        session.scope.launch {
            try {
                when (kind) {
                    EditorKind.Reply -> {
                        val sent = session.api.createComment(route.postId, route.targetId.takeIf { it != 0L }, content)
                        session.written.add(0, sent)
                    }
                    EditorKind.EditComment -> session.comments.update(session.api.editComment(route.targetId, content))
                    EditorKind.EditPost -> session.posts.update(session.api.editPost(route.postId, content))
                    EditorKind.Message -> session.api.sendMessage(route.targetId, content)
                }
                app.drafts.remove(draftKey)
                app.toast(if (editing) "Saved" else "Sent")
                onClose()
            } catch (e: LemmyException) {
                app.drafts.put(draftKey, content)
                if (e.isLoginRefused) session.expired = true
                error = "${e.message}. Your text is saved as a draft."
                sending = false
            }
        }
    }

    BackHandler { if (sending) return@BackHandler else if (changed) leaving = true else close(keepDraft = false) }

    val title = when (kind) {
        EditorKind.Reply -> "Reply to ${route.name}"
        EditorKind.Message -> "Message to ${route.name}"
        EditorKind.EditComment -> "Edit comment"
        EditorKind.EditPost -> "Edit post text"
    }
    Scaffold(
        topBar = {
            AppBar(title, "as $me", onNav = { if (!sending) { if (changed) leaving = true else close(keepDraft = false) } }) {
                if (!editing && source.isNotBlank()) CompactButton("quote", enabled = !sending) { text = text.quote(source) }
                CompactButton("format", enabled = !sending) {
                    scope.launch { app.settings.update { it.copy(formattingBar = !it.formattingBar) } }
                }
                CompactButton(if (sending) "sending…" else if (editing) "save" else "send", enabled = changed && !sending, onClick = ::send)
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().padding(12.dp)) {
            if (!editing && source.isNotBlank()) Column(
                Modifier.fillMaxWidth().heightIn(max = 160.dp).background(LocalListColors.current.panel)
                    .verticalScroll(rememberScrollState()).padding(10.dp),
            ) { Markdown(source) }
            error?.let { Text(it, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp).focusRequester(focus),
                enabled = !sending,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            if (settings.formattingBar) Row(Modifier.horizontalScroll(rememberScrollState())) {
                CompactButton("bold") { text = text.wrap("**") }
                CompactButton("italic") { text = text.wrap("*") }
                CompactButton("strike") { text = text.wrap("~~") }
                CompactButton("spoiler") { text = text.spoiler() }
                CompactButton("link") { linking = true }
            }
        }
    }

    if (leaving) Dialog({ leaving = false }, "Keep draft", { close(keepDraft = true) }, cancel = "Keep writing") {
        Column {
            Text("You haven't sent this. Keep it as a draft for next time?")
            CompactButton("discard it") { close(keepDraft = false) }
        }
    }
    if (linking) LinkDialog(text.text.substring(text.selection.min, text.selection.max), { linking = false }) { label, address ->
        linking = false
        text = text.link(label, address)
    }
}

@Composable
private fun LinkDialog(selected: String, onClose: () -> Unit, onAdd: (String, String) -> Unit) {
    val isAddress = "://" in selected
    var label by rememberSaveable { mutableStateOf(if (isAddress) "" else selected) }
    var address by rememberSaveable { mutableStateOf(if (isAddress) selected else "") }
    Dialog(onClose, "Add", { onAdd(label, address) }, enabled = address.isNotBlank()) {
        Column {
            OutlinedTextField(label, { label = it }, label = { Text("Text") }, singleLine = true)
            OutlinedTextField(address, { address = it }, label = { Text("Address") }, singleLine = true)
        }
    }
}
