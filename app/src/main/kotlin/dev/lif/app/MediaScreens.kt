package dev.lif.app

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.activity.compose.LocalActivity
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import okhttp3.Request
import java.io.IOException

/** Hides the system bars while [fullscreen], and always brings them back on leaving. */
@Composable
private fun SystemBars(fullscreen: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    LaunchedEffect(fullscreen) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (fullscreen) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
    }
    DisposableEffect(controller) {
        val darkIcons = controller.isAppearanceLightStatusBars
        controller.isAppearanceLightStatusBars = false // Media screens are black in every theme.
        onDispose {
            controller.isAppearanceLightStatusBars = darkIcons
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun MediaBar(url: String, onBack: () -> Unit, onSave: (() -> Unit)?) {
    val context = LocalContext.current
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Row(
            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).statusBarsPadding(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphButton("←", "Back", onClick = onBack)
            Box(Modifier.weight(1f))
            if (onSave != null) TextButton(onSave) { Text("Save", color = Color.White) }
            TextButton({ context.copyText(url) }) { Text("Copy URL", color = Color.White) }
            TextButton({ context.shareText(url) }) { Text("Share", color = Color.White) }
        }
    }
}

@Composable
fun ImageScreen(app: LifApp, url: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var controls by rememberSaveable { mutableStateOf(true) }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    SystemBars(fullscreen = !controls)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val request = remember(url, attempt) {
            ImageRequest.Builder(context).data(url).listener(
                onStart = { loading = true; failed = false },
                onError = { _, _ -> loading = false; failed = true },
                onSuccess = { _, _ -> loading = false },
            ).build()
        }
        ZoomableAsyncImage(
            model = request, contentDescription = "Image", modifier = Modifier.fillMaxSize(),
            onClick = { controls = !controls },
        )
        if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
        if (failed) TextButton({ attempt++ }, Modifier.align(Alignment.Center)) {
            Text("Couldn't load the image. Tap to try again.", color = Color.White)
        }
        if (controls) {
            val save = if (Build.VERSION.SDK_INT < 29) null else {
                {
                    scope.launch {
                        context.toast(if (saveImage(app, url)) "Saved to Pictures/LIF" else "Couldn't save the image")
                    }
                    Unit
                }
            }
            MediaBar(url, onBack, save)
        }
    }
}

@RequiresApi(29)
private suspend fun saveImage(app: LifApp, url: String): Boolean = withContext(Dispatchers.IO) {
    val resolver = (app as Context).contentResolver
    try {
        app.http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            val type = response.body.contentType()?.let { "${it.type}/${it.subtype}" }
            if (!response.isSuccessful || type?.startsWith("image/") != true) return@withContext false
            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "img"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "lif-${System.currentTimeMillis()}.$extension")
                put(MediaStore.Images.Media.MIME_TYPE, type)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LIF")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
            try {
                (resolver.openOutputStream(uri) ?: throw IOException("No output")).use { response.body.byteStream().copyTo(it) }
            } catch (e: IOException) {
                resolver.delete(uri, null, null)
                throw e
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            true
        }
    } catch (_: IOException) {
        false
    }
}

@Composable
fun VideoScreen(url: String, onBack: () -> Unit) {
    val context = LocalContext.current
    var controls by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(url))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { failed = true }
        }
        player.addListener(listener)
        onDispose { player.release() }
    }
    LifecycleStartEffect(player) {
        player.play()
        onStopOrDispose { player.pause() }
    }
    SystemBars(fullscreen = !controls)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    keepScreenOn = true
                    setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { v -> controls = v == android.view.View.VISIBLE },
                    )
                }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize(),
        )
        if (failed) TextButton({ failed = false; player.prepare() }, Modifier.align(Alignment.Center)) {
            Text("Couldn't play the video. Tap to try again.", color = Color.White)
        }
        if (controls) MediaBar(url, onBack, onSave = null)
    }
}
