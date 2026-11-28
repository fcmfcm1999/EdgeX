package com.fan.edgex.hook

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import com.fan.edgex.BuildConfig
import com.fan.edgex.config.HookConfigSnapshot
import de.robv.android.xposed.XposedBridge

/**
 * Passive, zero-wakelock update check scheduler running inside system_server.
 *
 * On ACTION_USER_PRESENT (screen unlock), performs an O(1) in-memory interval check
 * and validated-network check, then wakes the EdgeX app process via an explicit
 * broadcast with FLAG_INCLUDE_STOPPED_PACKAGES. No network I/O runs in system_server.
 */
object UpdateCheckScheduler {

    const val CHECK_INTERVAL_MS = 48L * 60L * 60L * 1000L // 48 hours
    const val INITIAL_DELAY_AFTER_BOOT_MS = 2L * 60L * 1000L // 2 minutes

    private val lock = Any()
    private var lastTriggerElapsedMs: Long = 0L

    fun onUserPresent(context: Context, autoCheckEnabled: Boolean) {
        if (!autoCheckEnabled) return

        val nowElapsed = SystemClock.elapsedRealtime()
        val hasNetwork = hasValidatedNetwork(context)
        val shouldDispatch = synchronized(lock) {
            if (!shouldTrigger(nowElapsed, lastTriggerElapsedMs, autoCheckEnabled, hasNetwork)) {
                false
            } else {
                lastTriggerElapsedMs = nowElapsed
                true
            }
        }
        if (!shouldDispatch) return

        runCatching {
            val intent = Intent(HookConfigSnapshot.ACTION_BACKGROUND_UPDATE_CHECK).apply {
                setPackage(BuildConfig.APPLICATION_ID)
                addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            }
            context.sendBroadcast(intent)
        }.onFailure {
            XposedBridge.log("EdgeX: UpdateCheckScheduler broadcast failed: ${it.message}")
        }
    }

    internal fun shouldTrigger(
        nowElapsedMs: Long,
        lastTriggerElapsedMs: Long,
        enabled: Boolean,
        hasNetwork: Boolean,
        intervalMs: Long = CHECK_INTERVAL_MS,
        initialDelayMs: Long = INITIAL_DELAY_AFTER_BOOT_MS,
    ): Boolean {
        if (!enabled || !hasNetwork) return false
        if (lastTriggerElapsedMs <= 0L) {
            return nowElapsedMs >= initialDelayMs
        }
        return nowElapsedMs - lastTriggerElapsedMs >= intervalMs
    }

    private fun hasValidatedNetwork(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)
}
