package dev.lif.app

import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.LemmyV3Client
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.Cache
import okhttp3.OkHttpClient

class LifApp : Application(), SingletonImageLoader.Factory {
    val settings by lazy { SettingsStore(this) }
    val accounts by lazy { AccountStore(this) }
    val drafts by lazy { DraftStore(this) }
    val mail by lazy { MailNotifier(this) }

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .callTimeout(60, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS) // Fetching a community from another server can take a while.
            .cache(Cache(cacheDir.resolve("http"), 20L * 1024 * 1024))
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", "LIF-Android/${BuildConfig.VERSION_NAME}").build())
            }
            .build()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: Session? = null
    val feeds by lazy { FeedStore(noBackupFilesDir.resolve("feed.json"), scope) }

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            settings.settings.map { it.mailCheck }.distinctUntilChanged().collect { MailJob.schedule(this@LifApp, it) }
        }
    }

    /** The same session for as long as the server and login stay the same, even if the screen is rebuilt. */
    fun session(host: String, account: Account?): Session {
        session?.let { if (it.host == host && it.account?.token == account?.token) return it }
        session?.scope?.cancel()
        return Session(this, host, account).also { session = it }
    }

    /** Saves a new login and starts using it. */
    suspend fun use(account: Account) {
        accounts.save(account)
        settings.update { it.copy(host = account.host, account = account.address, servers = (it.servers + account.host).distinct()) }
    }

    fun switchTo(account: Account) { scope.launch { use(account) } }

    fun browseAsGuest() { scope.launch { settings.update { it.copy(account = null) } } }

    /** Goes to [host], with an account there if there is one. */
    fun switchTo(host: String) {
        scope.launch {
            val account = accounts.accounts.first().firstOrNull { it.host == host }
            settings.update { it.copy(host = host, account = account?.address) }
        }
    }

    /** Forgets [account] here and ends its login on the server. */
    fun remove(account: Account) {
        scope.launch {
            settings.update { if (it.account == account.address) it.copy(account = null) else it }
            accounts.remove(account.address)
            mail.forget(account)
            try {
                LemmyV3Client.forHost(account.host, http, account.token).logout()
            } catch (_: LemmyException) {
                // The login is gone from this phone either way.
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { http }))
                add(if (Build.VERSION.SDK_INT >= 28) AnimatedImageDecoder.Factory() else GifDecoder.Factory())
            }
            .crossfade(true)
            .build()
}
