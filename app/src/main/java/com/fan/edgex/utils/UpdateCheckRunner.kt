package com.fan.edgex.utils

import android.content.Context
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates background update checks for both EdgeX App releases and
 * Supporter Extras (Premium DEX) updates, preventing overlapping runs.
 */
object UpdateCheckRunner {

    private const val TAG = "UpdateCheckRunner"
    private val running = AtomicBoolean(false)

    fun run(context: Context, force: Boolean = false) {
        val appContext = context.applicationContext
        if (!force && !UpdateChecker.isAutoCheckEnabled(appContext)) return
        if (!running.compareAndSet(false, true)) return

        try {
            runCatching {
                UpdateChecker.checkAppUpdateInBackground(appContext, force)?.let { release ->
                    UpdateNotificationManager.notifyAppUpdate(appContext, release)
                }
            }.onFailure {
                Log.w(TAG, "App update check error", it)
            }

            runCatching {
                UpdateChecker.checkDexUpdateInBackground(appContext, force)?.let { dexInfo ->
                    UpdateNotificationManager.notifyDexUpdate(appContext, dexInfo)
                }
            }.onFailure {
                Log.w(TAG, "DEX update check error", it)
            }
        } finally {
            running.set(false)
        }
    }
}
