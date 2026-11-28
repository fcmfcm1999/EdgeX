package com.fan.edgex.hook

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.net.Uri
import com.fan.edgex.BuildConfig
import com.fan.edgex.R
import com.fan.edgex.config.HookConfigSnapshot
import com.fan.edgex.utils.UpdateChecker
import de.robv.android.xposed.XposedBridge

/**
 * Fallback update notification poster in system_server when the app process
 * does not have POST_NOTIFICATIONS permission granted (Option 1 hybrid strategy).
 *
 * Follows the same pattern as [FlashlightManager] and [GameModeManager].
 */
object SystemUpdateNotifier {

    private const val CHANNEL_ID = "edgex_app_update"
    private const val APP_NOTIFICATION_ID = 7393
    private const val DEX_NOTIFICATION_ID = 7394
    private const val REQUEST_CODE_OPEN_APP = 73930
    private const val REQUEST_CODE_VIEW_RELEASE = 73931
    private const val REQUEST_CODE_SKIP_VERSION = 73932
    private const val REQUEST_CODE_OPEN_PREMIUM = 73940

    fun showAppUpdate(
        context: Context,
        tag: String,
        version: String,
        body: String,
        url: String,
        title: String,
        summary: String,
        bigText: String,
    ) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            ensureChannel(nm)

            val openIntent = Intent().apply {
                component = ComponentName(BuildConfig.APPLICATION_ID, "com.fan.edgex.ui.MainActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_KIND, HookConfigSnapshot.UPDATE_KIND_APP)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_TAG, tag)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_VERSION, version)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_BODY, body)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_URL, url)
            }
            val openPi = PendingIntent.getActivity(
                context,
                REQUEST_CODE_OPEN_APP,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val skipIntent = Intent(HookConfigSnapshot.ACTION_SKIP_UPDATE_VERSION).apply {
                setPackage(BuildConfig.APPLICATION_ID)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_TAG, tag)
            }
            val skipPi = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE_SKIP_VERSION,
                skipIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val builder = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(buildIcon())
                .setContentTitle(title)
                .setContentText(summary)
                .setStyle(Notification.BigTextStyle().bigText(bigText))
                .setContentIntent(openPi)
                .setAutoCancel(true)

            if (UpdateChecker.isAllowedReleaseUrl(url)) {
                val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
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
                        ModuleRes.getString(R.string.update_view_release),
                        viewPi,
                    ).build(),
                )
            }

            builder.addAction(
                Notification.Action.Builder(
                    null,
                    ModuleRes.getString(R.string.update_skip_version),
                    skipPi,
                ).build(),
            )

            nm.notify(APP_NOTIFICATION_ID, builder.build())
        } catch (t: Throwable) {
            XposedBridge.log("EdgeX: SystemUpdateNotifier.showAppUpdate failed: ${t.message}")
        }
    }

    fun showDexUpdate(
        context: Context,
        hashPrefix: String,
        apiVersion: Int,
        title: String,
        summary: String,
    ) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            ensureChannel(nm)

            val openIntent = Intent().apply {
                component = ComponentName(BuildConfig.APPLICATION_ID, "com.fan.edgex.ui.MainActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(HookConfigSnapshot.EXTRA_UPDATE_KIND, HookConfigSnapshot.UPDATE_KIND_DEX)
                putExtra(HookConfigSnapshot.EXTRA_DEX_HASH_PREFIX, hashPrefix)
                putExtra(HookConfigSnapshot.EXTRA_DEX_API_VERSION, apiVersion)
            }
            val openPi = PendingIntent.getActivity(
                context,
                REQUEST_CODE_OPEN_PREMIUM,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(buildIcon())
                .setContentTitle(title)
                .setContentText(summary)
                .setStyle(Notification.BigTextStyle().bigText(summary))
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .build()

            nm.notify(DEX_NOTIFICATION_ID, notification)
        } catch (t: Throwable) {
            XposedBridge.log("EdgeX: SystemUpdateNotifier.showDexUpdate failed: ${t.message}")
        }
    }

    fun cancel(context: Context, kind: String?) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            when (kind) {
                HookConfigSnapshot.UPDATE_KIND_APP -> nm.cancel(APP_NOTIFICATION_ID)
                HookConfigSnapshot.UPDATE_KIND_DEX -> nm.cancel(DEX_NOTIFICATION_ID)
                else -> {
                    nm.cancel(APP_NOTIFICATION_ID)
                    nm.cancel(DEX_NOTIFICATION_ID)
                }
            }
        } catch (t: Throwable) {
            XposedBridge.log("EdgeX: SystemUpdateNotifier.cancel failed: ${t.message}")
        }
    }

    private fun ensureChannel(nm: NotificationManager) {
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                ModuleRes.getString(R.string.update_notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { setShowBadge(false) },
        )
    }

    private fun buildIcon(): Icon {
        val drawable = ModuleRes.getDrawable(R.drawable.ic_notifications)
        if (drawable != null) {
            val size = 96
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            return Icon.createWithBitmap(bmp)
        }
        return Icon.createWithResource("android", android.R.drawable.stat_sys_download_done)
    }
}
