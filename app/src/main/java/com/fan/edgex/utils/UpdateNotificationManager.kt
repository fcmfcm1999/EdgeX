package com.fan.edgex.utils

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import com.fan.edgex.R
import com.fan.edgex.config.HookConfigSnapshot
import com.fan.edgex.license.PremiumActivator
import com.fan.edgex.ui.MainActivity

/**
 * Posts update notifications using the Option 1 hybrid strategy:
 * - Primary: post directly from the app process when POST_NOTIFICATIONS is granted.
 * - Fallback: request system_server's SystemUpdateNotifier when POST_NOTIFICATIONS is not granted
 *   and the user has not disabled EdgeX's in-app auto-update toggle.
 */
object UpdateNotificationManager {

    private const val TAG = "UpdateNotificationMgr"
    private const val CHANNEL_ID = "edgex_app_update"
    private const val APP_NOTIFICATION_ID = 7393
    private const val DEX_NOTIFICATION_ID = 7394
    private const val REQUEST_CODE_OPEN_APP = 73930
    private const val REQUEST_CODE_VIEW_RELEASE = 73931
    private const val REQUEST_CODE_SKIP_VERSION = 73932
    private const val REQUEST_CODE_OPEN_PREMIUM = 73940

    fun canPostAppNotifications(context: Context): Boolean {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return false
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        return nm.areNotificationsEnabled()
    }

    fun notifyAppUpdate(context: Context, release: UpdateChecker.ReleaseInfo) {
        val title = context.getString(R.string.update_notification_app_title, release.versionName)
        val localizedBody = UpdateChecker.extractLocalizedBody(release.body, context)
        val summary = UpdateChecker.summarizeMarkdownForNotification(localizedBody, maxLength = 120)
            .ifBlank { context.getString(R.string.update_notification_app_fallback_text) }
        val bigText = UpdateChecker.summarizeMarkdownForNotification(localizedBody, maxLength = 400)
            .ifBlank { summary }

        if (canPostAppNotifications(context)) {
            postAppUpdateLocally(context, release, title, summary, bigText)
        } else {
            sendSystemFallbackAppUpdate(context, release, title, summary, bigText)
        }
    }

    fun notifyDexUpdate(context: Context, info: PremiumActivator.DexUpdateInfo) {
        val title = context.getString(R.string.update_notification_dex_title)
        val summary = context.getString(R.string.update_notification_dex_text, info.hashPrefix)

        if (canPostAppNotifications(context)) {
            postDexUpdateLocally(context, info, title, summary)
        } else {
            sendSystemFallbackDexUpdate(context, info, title, summary)
        }
    }

    fun cancel(context: Context, kind: String?) {
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            when (kind) {
                HookConfigSnapshot.UPDATE_KIND_APP -> nm?.cancel(APP_NOTIFICATION_ID)
                HookConfigSnapshot.UPDATE_KIND_DEX -> nm?.cancel(DEX_NOTIFICATION_ID)
                else -> {
                    nm?.cancel(APP_NOTIFICATION_ID)
                    nm?.cancel(DEX_NOTIFICATION_ID)
                }
            }
        }
        runCatching {
            context.sendBroadcast(
                Intent(HookConfigSnapshot.ACTION_CANCEL_UPDATE_NOTIFICATION).apply {
                    if (kind != null) putExtra(HookConfigSnapshot.EXTRA_UPDATE_KIND, kind)
                },
            )
        }
    }

    fun cancelStaleAppNotification(context: Context) {
        if (UpdateChecker.isLastNotifiedReleaseInstalled(context)) {
            cancel(context, HookConfigSnapshot.UPDATE_KIND_APP)
        }
    }

    private fun postAppUpdateLocally(
        context: Context,
        release: UpdateChecker.ReleaseInfo,
        title: String,
        summary: String,
        bigText: String,
    ) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            ensureChannel(context, nm)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_KIND, HookConfigSnapshot.UPDATE_KIND_APP)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_TAG, release.tagName)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_VERSION, release.versionName)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_BODY, release.body)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_URL, release.htmlUrl)
            }
            val openPi = PendingIntent.getActivity(
                context,
                REQUEST_CODE_OPEN_APP,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val skipIntent = Intent(HookConfigSnapshot.ACTION_SKIP_UPDATE_VERSION).apply {
                setPackage(context.packageName)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_TAG, release.tagName)
            }
            val skipPi = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE_SKIP_VERSION,
                skipIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val builder = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notifications)
                .setContentTitle(title)
                .setContentText(summary)
                .setStyle(Notification.BigTextStyle().bigText(bigText))
                .setContentIntent(openPi)
                .setAutoCancel(true)

            if (UpdateChecker.isAllowedReleaseUrl(release.htmlUrl)) {
                val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val viewPi = PendingIntent.getActivity(
                    context,
                    REQUEST_CODE_VIEW_RELEASE,
                    viewIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(
                    Notification.Action.Builder(
                        null,
                        context.getString(R.string.update_view_release),
                        viewPi,
                    ).build(),
                )
            }

            builder.addAction(
                Notification.Action.Builder(
                    null,
                    context.getString(R.string.update_skip_version),
                    skipPi,
                ).build(),
            )

            nm.notify(APP_NOTIFICATION_ID, builder.build())
        } catch (t: Throwable) {
            Log.w(TAG, "postAppUpdateLocally failed, trying system fallback", t)
            sendSystemFallbackAppUpdate(context, release, title, summary, bigText)
        }
    }

    private fun postDexUpdateLocally(
        context: Context,
        info: PremiumActivator.DexUpdateInfo,
        title: String,
        summary: String,
    ) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            ensureChannel(context, nm)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_KIND, HookConfigSnapshot.UPDATE_KIND_DEX)
                putExtra(HookConfigSnapshot.EXTRA_DEX_HASH_PREFIX, info.hashPrefix)
                putExtra(HookConfigSnapshot.EXTRA_DEX_API_VERSION, info.apiVersion)
            }
            val openPi = PendingIntent.getActivity(
                context,
                REQUEST_CODE_OPEN_PREMIUM,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notifications)
                .setContentTitle(title)
                .setContentText(summary)
                .setStyle(Notification.BigTextStyle().bigText(summary))
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .build()

            nm.notify(DEX_NOTIFICATION_ID, notification)
        } catch (t: Throwable) {
            Log.w(TAG, "postDexUpdateLocally failed, trying system fallback", t)
            sendSystemFallbackDexUpdate(context, info, title, summary)
        }
    }

    private fun sendSystemFallbackAppUpdate(
        context: Context,
        release: UpdateChecker.ReleaseInfo,
        title: String,
        summary: String,
        bigText: String,
    ) {
        runCatching {
            context.sendBroadcast(
                Intent(HookConfigSnapshot.ACTION_SHOW_UPDATE_NOTIFICATION).apply {
                    putExtra(HookConfigSnapshot.EXTRA_UPDATE_KIND, HookConfigSnapshot.UPDATE_KIND_APP)
                    putExtra(HookConfigSnapshot.EXTRA_UPDATE_TAG, release.tagName)
                    putExtra(HookConfigSnapshot.EXTRA_UPDATE_VERSION, release.versionName)
                    putExtra(HookConfigSnapshot.EXTRA_UPDATE_BODY, release.body)
                    putExtra(HookConfigSnapshot.EXTRA_UPDATE_URL, release.htmlUrl)
                    putExtra(HookConfigSnapshot.EXTRA_UPDATE_TITLE, title)
                    putExtra(HookConfigSnapshot.EXTRA_UPDATE_SUMMARY, summary)
                    putExtra(HookConfigSnapshot.EXTRA_UPDATE_BIG_TEXT, bigText)
                },
            )
        }.onFailure {
            Log.w(TAG, "sendSystemFallbackAppUpdate failed", it)
        }
    }

    private fun sendSystemFallbackDexUpdate(
        context: Context,
        info: PremiumActivator.DexUpdateInfo,
        title: String,
        summary: String,
    ) {
        runCatching {
            context.sendBroadcast(
                Intent(HookConfigSnapshot.ACTION_SHOW_UPDATE_NOTIFICATION).apply {
                    putExtra(HookConfigSnapshot.EXTRA_UPDATE_KIND, HookConfigSnapshot.UPDATE_KIND_DEX)
                    putExtra(HookConfigSnapshot.EXTRA_DEX_HASH_PREFIX, info.hashPrefix)
                    putExtra(HookConfigSnapshot.EXTRA_DEX_API_VERSION, info.apiVersion)
                    putExtra(HookConfigSnapshot.EXTRA_UPDATE_TITLE, title)
                    putExtra(HookConfigSnapshot.EXTRA_UPDATE_SUMMARY, summary)
                },
            )
        }.onFailure {
            Log.w(TAG, "sendSystemFallbackDexUpdate failed", it)
        }
    }

    private fun ensureChannel(context: Context, nm: NotificationManager) {
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.update_notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.update_notification_channel_desc)
                setShowBadge(false)
            },
        )
    }
}
