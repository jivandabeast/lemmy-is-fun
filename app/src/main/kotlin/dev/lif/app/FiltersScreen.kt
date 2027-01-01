package dev.lif.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.lif.lemmy.FilterKind
import dev.lif.lemmy.PostFilter
import kotlinx.coroutines.launch

/** Lists the filters, to add, change, delete or pause them. */
@Composable
fun FiltersScreen(app: LifApp, settings: Settings, onBack: () -> Unit) {
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    fun save(change: (List<PostFilter>) -> List<PostFilter>) { scope.launch { app.settings.update { it.copy(filters = change(it.filters)) } } }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PostFilter?>(null) }

    Scaffold(topBar = { AppBar("Post filters", onNav = onBack) { CompactButton("add") { adding = true } } }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            Toggle("Use the filters", "Hides matching posts in feeds and communities", settings.filtersOn) { on ->
                scope.launch { app.settings.update { it.copy(filtersOn = on) } }
            }
            if (settings.filters.isEmpty()) Caption("No filters yet", Modifier.padding(16.dp, 12.dp))
            settings.filters.forEach { filter ->
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = "Edit") { editing = filter }.padding(start = 16.dp, top = 6.dp, end = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(filter.text)
                        Caption(filter.kind.label + if (filter.community.isEmpty()) "" else ", only in ${filter.community}")
                    }
                    CompactButton("delete") {
                        actions.ask = Ask.Confirm("Delete the filter for \"${filter.text}\"?", "Delete") { save { it - filter } }
                    }
                }
            }
        }
    }
    if (adding) FilterDialog(PostFilter(FilterKind.Title, ""), { adding = false }) { new -> save { (it + new).distinct() } }
    editing?.let { old ->
        FilterDialog(old, { editing = null }, "Save") { new -> save { all -> all.map { if (it == old) new else it }.distinct() } }
    }
}

/** Asks for the details of a filter. [suggest] gives the text to start with for each kind. */
@Composable
fun FilterDialog(
    start: PostFilter, onClose: () -> Unit, confirm: String = "Add", suggest: (FilterKind) -> String = { "" }, onSave: (PostFilter) -> Unit,
) {
    var filter by remember { mutableStateOf(start) }
    val names = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)
    Dialog(onClose, confirm, { onClose(); onSave(filter.cleaned()) }, enabled = filter.cleaned().text.isNotEmpty()) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Hide posts by")
            FilterKind.entries.forEach { kind ->
                Choice(kind.label, kind == filter.kind) {
                    // What was typed stays, but a suggestion for one kind makes no sense for another.
                    val typed = filter.text.takeIf { it != suggest(filter.kind) }.orEmpty()
                    if (kind != filter.kind) filter = filter.copy(kind = kind, text = typed.ifEmpty { suggest(kind) })
                }
            }
            val (label, hint) = when (filter.kind) {
                FilterKind.Title -> "Text in the title" to "Also matches inside longer words"
                FilterKind.Community -> "Community" to "Without @server, hides that name on every server"
                FilterKind.Site -> "Website, like example.com" to "Includes its subdomains"
            }
            OutlinedTextField(
                filter.text, { filter = filter.copy(text = it) }, label = { Text(label) }, supportingText = { Text(hint) }, singleLine = true,
                keyboardOptions = if (filter.kind == FilterKind.Title) KeyboardOptions.Default else names,
            )
            if (filter.kind != FilterKind.Community) OutlinedTextField(
                filter.community, { filter = filter.copy(community = it) }, label = { Text("Only in community, if any") },
                singleLine = true, keyboardOptions = names,
            )
        }
    }
}
