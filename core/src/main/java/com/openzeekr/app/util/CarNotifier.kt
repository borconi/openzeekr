package com.openzeekr.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.openzeekr.app.AppForeground
import com.openzeekr.app.net.model.InboxMessage
import com.openzeekr.core.R

/**
 * Surfaces push and polled inbox messages on separate Android channels, so charging, security,
 * controls, updates, service and news can each be silenced independently. The ongoing "Digital key"
 * foreground-service notification has its own channel. Unknown messages and FCM notifications
 * displayed directly by the SDK retain the original car_alerts channel as a fallback.
 */
object CarNotifier {
    /** Intent extra carrying a message-centre deep link (push `url`, e.g. zeekr-overseas://…). */
    const val EXTRA_DEEP_LINK = "com.openzeekr.app.extra.DEEP_LINK"

    // Labels refresh once per process; revisit this cache if translations are added.
    private var channelsRegistered = false

    @Synchronized
    fun ensureChannels(ctx: Context) {
        if (channelsRegistered || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = ctx.getSystemService(NotificationManager::class.java) ?: return
        val legacy = mgr.getNotificationChannel(CarNotificationCategory.OTHER.channelId)
        for (category in CarNotificationCategory.entries) {
            val name = ctx.getString(category.nameRes)
            val channel = mgr.getNotificationChannel(category.channelId)
                ?: NotificationChannel(category.channelId, name, legacy?.importance ?: NotificationManager.IMPORTANCE_HIGH).apply {
                    // Seed NEW categories from the old channel: splitting must not unmute alerts or
                    // discard the user's chosen sound. Existing categories keep their own settings.
                    legacy?.let {
                        setSound(it.sound, it.audioAttributes)
                        vibrationPattern = it.vibrationPattern
                        enableVibration(it.shouldVibrate())
                        enableLights(it.shouldShowLights())
                        lightColor = it.lightColor
                        setShowBadge(it.canShowBadge())
                        // Android doesn't let apps copy per-channel lockscreen/DND user overrides.
                    }
                }
            channel.name = name
            channel.description = ctx.getString(category.descriptionRes)
            mgr.createNotificationChannel(channel)
        }
        // Only cache successful registration. Notification bursts need no more channel IPC calls.
        channelsRegistered = true
    }

    // ---- the car's own report of a command the user just sent ("Operation log: Flash blinkers success.")
    //
    // When the user taps a control in the open app, the app already shows the result on the page. The cloud
    // then also files an "operation log" message, which would arrive as a notification saying the same thing
    // a moment later. That echo is not posted. It is recognised by time, not by wording (the wording is the
    // server's and follows the account's language): a message of the general or vehicle-control kind that
    // lands shortly after a command sent from the open app. Security, charging, update, service and news
    // messages are never held back, and a command sent while the app is NOT open (widget, watch) keeps its
    // notification, because there it is the only confirmation.

    /** Wall-clock time of the last cloud command sent while the app was open; 0 = none. */
    @Volatile private var commandSentAtMs = 0L

    /** Called when a command goes out through the cloud. Only counts while the app is on screen. */
    fun noteCommandSent() {
        if (AppForeground.isForeground) commandSentAtMs = System.currentTimeMillis()
    }

    private fun echoesOwnCommand(msg: InboxMessage, category: CarNotificationCategory): Boolean {
        if (category != CarNotificationCategory.OTHER && category != CarNotificationCategory.VEHICLE) return false
        // The stock English title, as a second way in for the moment the app is open.
        if (AppForeground.isForeground && msg.title?.trim().equals(OPERATION_LOG_TITLE, ignoreCase = true)) return true
        val sentAt = commandSentAtMs
        if (sentAt == 0L) return false
        val now = System.currentTimeMillis()
        // By arrival (a push, seconds later) or by the message's own time (the background inbox check can
        // deliver it minutes later; the server's clock may differ a little from the phone's).
        val arrivedSoonAfter = now - sentAt in 0..ECHO_WINDOW_MS
        val stampedSoonAfter = msg.timeMs?.let { it - sentAt in -ECHO_CLOCK_SKEW_MS..ECHO_WINDOW_MS } == true
        return arrivedSoonAfter || stampedSoonAfter
    }

    private const val OPERATION_LOG_TITLE = "Operation log"
    private const val ECHO_WINDOW_MS = 90_000L
    private const val ECHO_CLOCK_SKEW_MS = 30_000L

    /** Post one car message. No-ops (via runCatching) if POST_NOTIFICATIONS isn't granted. */
    fun notify(ctx: Context, msg: InboxMessage) {
        val category = CarNotificationCategory.forMessage(msg)
        if (echoesOwnCommand(msg, category)) return     // already shown in the app; it stays in the inbox
        ensureChannels(ctx)
        val title = msg.title?.takeIf { it.isNotBlank() } ?: "Zeekr"
        val text = msg.body?.takeIf { it.isNotBlank() }.orEmpty()
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            // Carry the push/message deep link (redirectUrl) so a tap can route to it; harmless
            // when absent (falls back to plain "open the app").
            ?.apply { msg.redirectUrl?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_DEEP_LINK, it) } }
        val pi = launch?.let {
            PendingIntent.getActivity(
                ctx, msg.notifId(), it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val n = NotificationCompat.Builder(ctx, category.channelId)
            .setSmallIcon(R.drawable.ic_logo)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .apply { pi?.let { setContentIntent(it) } }
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(msg.notifId(), n) }
    }

    /**
     * Post a standalone, app-generated alert (not an inbox message) on [category]'s channel - e.g. the
     * walk-away lock verification warning that the car couldn't lock because a door is open. Reusing a
     * stable [notifId] per alert kind means later calls UPDATE the same notification instead of stacking.
     * [ongoing] keeps it sticky while the condition persists (cleared with a final non-ongoing update or
     * [cancelAlert]). No-ops (via runCatching) when POST_NOTIFICATIONS isn't granted.
     */
    fun notifyAlert(
        ctx: Context,
        category: CarNotificationCategory,
        title: String,
        text: String,
        notifId: Int,
        ongoing: Boolean = false,
        action: NotificationCompat.Action? = null,
    ) {
        ensureChannels(ctx)
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = launch?.let {
            PendingIntent.getActivity(
                ctx, notifId, it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val n = NotificationCompat.Builder(ctx, category.channelId)
            .setSmallIcon(R.drawable.ic_logo)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .apply { pi?.let { setContentIntent(it) } }
            .apply { action?.let { addAction(it) } }
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(notifId, n) }
    }

    /** Dismiss an alert previously posted by [notifyAlert]. */
    fun cancelAlert(ctx: Context, notifId: Int) {
        runCatching { NotificationManagerCompat.from(ctx).cancel(notifId) }
    }

    /** Stable notification id for the walk-away lock-verification alert (so updates replace it). */
    const val LOCK_ALERT_ID = 0x10C7

    private fun InboxMessage.notifId(): Int = (id ?: "$title:$timeMs").hashCode()
}
