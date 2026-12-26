package dev.lif.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsService
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Opens a URL in the right place. The second value is the content type, when the server gave one. */
typealias LinkOpener = (url: String, contentType: String?) -> Unit

val LocalLinkOpener = staticCompositionLocalOf<LinkOpener> { { _, _ -> } }

fun Context.toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

/** Opens the phone's default browser, or the app that handles this kind of link. */
fun Context.openInBrowser(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        toast("No browser is installed")
    }
}

/** Opens a tab of the browser with the given package name on top of the app. */
fun Context.openTab(url: String, browser: String) {
    try {
        // Without naming the browser, the default app gets the link, which may just pass it on to somewhere else.
        val tab = CustomTabsIntent.Builder().setShowTitle(true).build()
        tab.intent.setPackage(browser)
        tab.launchUrl(this, Uri.parse(url))
    } catch (_: ActivityNotFoundException) {
        openInBrowser(url) // That browser is no longer installed.
    }
}

/** Package names and names of installed browsers that can show a tab inside another app. */
fun Context.tabBrowsers(): List<Pair<String, String>> =
    packageManager.queryIntentServices(Intent(CustomTabsService.ACTION_CUSTOM_TABS_CONNECTION), 0)
        .map { it.serviceInfo.packageName to it.serviceInfo.applicationInfo.loadLabel(packageManager).toString() }
        .distinctBy { it.first }.sortedBy { it.second.lowercase() }

fun Context.defaultBrowserName(): String? =
    packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), PackageManager.MATCH_DEFAULT_ONLY)
        ?.takeIf { it.activityInfo.packageName != "android" }?.loadLabel(packageManager)?.toString()

fun Context.shareText(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, null))
}

fun Context.copyText(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", text))
    toast("Copied")
}

@Composable
fun GlyphButton(glyph: String, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled, modifier = Modifier.semantics { contentDescription = label }) {
        Text(glyph, fontSize = 20.sp, modifier = Modifier.clearAndSetSemantics { })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBar(
    title: String,
    subtitle: String? = null,
    navGlyph: String = "←",
    navLabel: String = "Back",
    onNav: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = {
            Column {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                if (subtitle != null) {
                    Text(
                        subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        navigationIcon = { if (onNav != null) GlyphButton(navGlyph, navLabel, onClick = onNav) },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    )
}

/** Dropdown with an outline, so it stands out when the theme is black. */
@Composable
fun Menu(open: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = DropdownMenu(
    open, onDismiss, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), content = content,
)

/** An outline, so dialogs stand out when the theme is black. */
@Composable
fun Modifier.outlined() = border(1.dp, MaterialTheme.colorScheme.outlineVariant, AlertDialogDefaults.shape)

@Composable
fun MoreButton(items: @Composable ColumnScope.(pick: (() -> Unit) -> (() -> Unit)) -> Unit) = MenuButton({ open ->
    CompactButton("⋯", Modifier.semantics { contentDescription = "More actions" }, onClick = open)
}, items)

/** Side by side arrows. [onVote] gets 1 or -1. */
@Composable
fun VoteButtons(vote: Int?, onVote: (Int) -> Unit) = Row {
    VoteArrow(1, vote, Modifier.size(40.dp), onVote)
    if (LocalActions.current.session.downvotes) VoteArrow(-1, vote, Modifier.size(40.dp), onVote)
}

@Composable
fun VoteArrow(direction: Int, vote: Int?, modifier: Modifier = Modifier, onVote: (Int) -> Unit) {
    val colors = LocalListColors.current
    val on = vote == direction
    Box(
        modifier.toggleable(on, role = Role.Button) { onVote(direction) }
            .semantics { contentDescription = if (direction == 1) "Upvote" else "Downvote" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (direction == 1) "▲" else "▼", Modifier.clearAndSetSemantics { },
            color = when { !on -> MaterialTheme.colorScheme.onSurfaceVariant; direction == 1 -> colors.upvoted; else -> colors.downvoted },
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** A button that opens a menu. Items wrap their action in `pick`, which closes the menu first. */
@Composable
fun MenuButton(
    button: @Composable (open: () -> Unit) -> Unit,
    items: @Composable ColumnScope.(pick: (() -> Unit) -> (() -> Unit)) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        button { open = true }
        Menu(open, { open = false }) { items { action -> { open = false; action() } } }
    }
}

/** Text button without Material's tall touch padding, for rows of actions inside dense lists. */
@Composable
fun CompactButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        TextButton(
            onClick, enabled = enabled, // A minimum set here replaces the wider Material one, so a full strip fits on one line.
            modifier = modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp),
            contentPadding = PaddingValues(horizontal = 6.dp),
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }
    }
}

/** Shown at the end of a list or in place of an empty one. */
@Composable
fun LoadState(
    loading: Boolean, error: String?, emptyMessage: String?, onRetry: () -> Unit, extra: @Composable () -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            loading -> CircularProgressIndicator()
            error != null -> {
                Text(error, textAlign = TextAlign.Center)
                TextButton(onRetry) { Text("Try again") }
                extra()
            }
            emptyMessage != null -> Text(emptyMessage, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
