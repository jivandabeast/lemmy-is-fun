package dev.lif.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.lif.lemmy.InboxFilter
import dev.lif.lemmy.InboxItem
import dev.lif.lemmy.InboxPager
import dev.lif.lemmy.LemmyException
import dev.lif.lemmy.LemmyV3Client
import dev.lif.lemmy.address
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** How often to look for new mail. Android runs nothing more often than every 15 minutes. */
enum class MailCheck(val label: String, val minutes: Long) {
    Off("Never", 0), Quarter("Every 15 minutes", 15), Half("Every 30 minutes", 30),
    Hour("Every hour", 60), SixHours("Every 6 hours", 6 * 60), Day("Once a day", 24 * 60)
}

private val Context.mailData by preferencesDataStore("mail")

/** Tells the user about new mail, with one notification for each account. */
class MailNotifier(private val app: LifApp) {
    private val manager = app.getSystemService(NotificationManager::class.java)

    /** When the newest item was written that the user has seen or been told about. */
    private fun newest(account: Account) = stringPreferencesKey(account.address)

    suspend fun check() {
        // Mail found now would count as told, and stay unknown once notifications are allowed.
        if (!manager.areNotificationsEnabled()) return
        for (account in app.accounts.accounts.first()) {
            try {
                check(account)
            } catch (_: LemmyException) {
                // The next check tries again.
            }
        }
    }

    private suspend fun check(account: Account) {
        val api = LemmyV3Client.forHost(account.host, app.http, account.token)
        val count = api.unreadCount().total
        if (count == 0) return hide(account) // Read on another device.
        val latest = InboxPager(api, InboxFilter.Unread, account.personId).next().firstOrNull() ?: return
        if (isNew(latest.published, app.mailData.data.first()[newest(account)])) {
            show(account, count, latest)
            remember(account, latest.published)
        }
    }

    /** The user is looking at [items] in the inbox of [account]. */
    suspend fun seen(account: Account, items: List<InboxItem>) {
        hide(account)
        items.maxOfOrNull { it.published }?.let { remember(account, it) }
    }

    fun hide(account: Account) = manager.cancel(account.address, ID)

    suspend fun forget(account: Account) {
        hide(account)
        app.mailData.edit { it.remove(newest(account)) }
    }

    private suspend fun remember(account: Account, published: String) {
        app.mailData.edit { if (isNew(published, it[newest(account)])) it[newest(account)] = published }
    }

    private fun show(account: Account, count: Int, latest: InboxItem) {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Inbox", NotificationManager.IMPORTANCE_DEFAULT))
        val (sender, text) = when (latest) {
            is InboxItem.OnComment -> latest.view.creator to latest.view.comment.content
            is InboxItem.Message -> latest.view.creator to latest.view.privateMessage.content
        }
        val open = Intent(app, MainActivity::class.java).putExtra(MainActivity.INBOX_OF, account.address)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        // Extras don't tell pending intents apart, so each account needs its own number.
        val tap = PendingIntent.getActivity(
            app, account.address.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val preview = "${sender.address}: ${plainText(text).take(500)}"
        manager.notify(
            account.address, ID,
            Notification.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_mail)
                .setContentTitle("$count unread in your inbox")
                .setContentText(preview)
                .setStyle(Notification.BigTextStyle().bigText(preview))
                .setSubText(account.address)
                .setNumber(count)
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build(),
        )
    }

    private companion object {
        const val CHANNEL = "inbox"
        const val ID = 1
    }
}

/** Whether mail written at [published] came after the [newest] known. Lemmy's times sort as text. */
fun isNew(published: String, newest: String?) = newest == null || published > newest

/** Looks for mail in the background, as often as set in Settings. */
@SuppressLint("SpecifyJobSchedulerIdRange") // Nothing else in the app schedules jobs.
class MailJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = scope.launch {
            (application as LifApp).mail.check()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ID = 1

        /** Scheduling again starts the wait over, so a job that is already right is left alone. */
        fun schedule(context: Context, check: MailCheck) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val millis = check.minutes * 60_000
            if (check == MailCheck.Off) scheduler.cancel(ID)
            else if (scheduler.getPendingJob(ID)?.intervalMillis != millis) scheduler.schedule(
                JobInfo.Builder(ID, ComponentName(context, MailJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(millis)
                    .setPersisted(true)
                    .build(),
            )
        }
    }
}
