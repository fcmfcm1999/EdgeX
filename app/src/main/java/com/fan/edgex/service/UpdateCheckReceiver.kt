package com.fan.edgex.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.fan.edgex.config.HookConfigSnapshot
import com.fan.edgex.utils.UpdateCheckRunner
import com.fan.edgex.utils.UpdateChecker
import com.fan.edgex.utils.UpdateNotificationManager
import kotlin.concurrent.thread

/**
 * Receives wakeup broadcasts from system_server's [com.fan.edgex.hook.UpdateCheckScheduler]
 * and notification action broadcasts (e.g. Skip this version).
 */
class UpdateCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            HookConfigSnapshot.ACTION_BACKGROUND_UPDATE_CHECK -> {
                val force = intent.getBooleanExtra(HookConfigSnapshot.EXTRA_UPDATE_FORCE, false)
                val appContext = context.applicationContext
                val pendingResult = goAsync()
                thread(name = "EdgeXBackgroundUpdateCheck") {
                    try {
                        UpdateCheckRunner.run(appContext, force = force)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            HookConfigSnapshot.ACTION_SKIP_UPDATE_VERSION -> {
                val tag = intent.getStringExtra(HookConfigSnapshot.EXTRA_UPDATE_TAG).orEmpty()
                if (tag.isNotBlank()) {
                    UpdateChecker.skipVersion(context, tag)
                }
                UpdateNotificationManager.cancel(context, HookConfigSnapshot.UPDATE_KIND_APP)
            }
        }
    }
}
