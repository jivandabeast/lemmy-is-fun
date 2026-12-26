package dev.lif.app

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.lif.lemmy.hostOf

/** Android blocks unencrypted pages inside apps, and nearly every site has an encrypted one. */
private fun secure(url: String) = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url

/** A small web browser, for reading a link without leaving the app. */
@SuppressLint("SetJavaScriptEnabled") // Most sites are blank without it. No app code is exposed to the page.
@Composable
fun BrowserScreen(url: String, onBack: () -> Unit) {
    val context = LocalContext.current
    var address by remember { mutableStateOf(url) }
    var title by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var canGoBack by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val web = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val target = request.url
                    when (target.scheme) {
                        "https" -> return false
                        "http" -> if (request.isForMainFrame) view.loadUrl(secure(target.toString())) else return false
                        // Such as mailto: and tel:. Only on a tap, so a page can't open other apps by itself.
                        "mailto", "tel", "sms", "geo", "market" -> if (request.hasGesture()) try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, target))
                        } catch (_: ActivityNotFoundException) {
                            context.toast("No app can open this link")
                        }
                    }
                    return true
                }

                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    address = url
                    title = null
                    error = null
                }

                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    address = url
                    canGoBack = view.canGoBack()
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                    if (request.isForMainFrame) error = "Couldn't open this page"
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, percent: Int) { progress = percent / 100f }
                override fun onReceivedTitle(view: WebView, text: String) { title = text }
            }
            setDownloadListener { file, _, _, _, _ -> if (Uri.parse(file).scheme == "https") context.openInBrowser(file) }
            loadUrl(secure(url))
        }
    }
    DisposableEffect(web) { onDispose { web.destroy() } }
    LifecycleResumeEffect(web) {
        web.onResume()
        onPauseOrDispose { web.onPause() } // Stops sound and video when leaving the app.
    }
    BackHandler(canGoBack) { web.goBack() }

    Scaffold(
        topBar = {
            AppBar(title ?: hostOf(address), hostOf(address), navGlyph = "✕", navLabel = "Close", onNav = onBack) {
                MenuButton({ open -> GlyphButton("⋮", "More", onClick = open) }) { pick ->
                    DropdownMenuItem({ Text("Refresh") }, pick { web.reload() })
                    DropdownMenuItem({ Text("Share") }, pick { context.shareText(address) })
                    DropdownMenuItem({ Text("Copy link") }, pick { context.copyText(address) })
                    DropdownMenuItem({ Text("Open in browser") }, pick { context.openInBrowser(address) })
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).imePadding().fillMaxSize()) {
            if (error == null) AndroidView({ web }, Modifier.fillMaxSize())
            else LoadState(false, error, null, { error = null; web.reload() }) {
                CompactButton("open in browser") { context.openInBrowser(address) }
            }
            if (error == null && progress < 1f) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
        }
    }
}
