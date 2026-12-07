package com.fan.edgex.hook

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Binder
import android.view.accessibility.AccessibilityManager
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers

/**
 * Performs system global actions (back, home, recents, notifications, quick settings,
 * power dialog, lock screen, screenshot, etc.) from inside system_server.
 *
 * Strategy:
 * 1. Primary path: invoke AccessibilityManagerService's SystemActionPerformer#performSystemAction
 *    directly with cleared Binder identity (avoids creating a fake AccessibilityService or
 *    depending on InteractionBridge signatures).
 * 2. Fallback path: lazily create a FakeAccessibilityService bound to InteractionBridge's
 *    connectionId (supporting both Android 17+ per-user and Android 16- singleton bridges)
 *    and call AccessibilityService#performGlobalAction.
 */
object GlobalActionHelper {

    private const val TAG = "EdgeX"

    // Global action constants (from AccessibilityService)
    const val GLOBAL_ACTION_BACK = 1
    const val GLOBAL_ACTION_HOME = 2
    const val GLOBAL_ACTION_RECENTS = 3
    const val GLOBAL_ACTION_NOTIFICATIONS = 4
    const val GLOBAL_ACTION_QUICK_SETTINGS = 5
    const val GLOBAL_ACTION_POWER_DIALOG = 6
    const val GLOBAL_ACTION_LOCK_SCREEN = 8
    const val GLOBAL_ACTION_TAKE_SCREENSHOT = 9
    const val GLOBAL_ACTION_PASTE = 11

    @Volatile
    private var cachedManagerService: Any? = null

    @Volatile
    private var cachedPerformer: AccessibilityBridgeResolver.SystemActionPerformerHandle? = null

    @Volatile
    private var fakeService: FakeAccessibilityService? = null

    /**
     * Perform a global action like back, home, recents, etc.
     * Must be called from system_server process.
     */
    fun performGlobalAction(context: Context, action: Int): Boolean {
        if (performViaSystemActionPerformer(context, action)) {
            return true
        }
        return performViaFakeService(context, action)
    }

    private fun performViaSystemActionPerformer(context: Context, action: Int): Boolean {
        return try {
            val performer = getOrCreatePerformer(context) ?: return false
            val identity = Binder.clearCallingIdentity()
            try {
                performer.perform(action)
            } finally {
                Binder.restoreCallingIdentity(identity)
            }
        } catch (e: Throwable) {
            cachedPerformer = null
            XposedBridge.log("$TAG: SystemActionPerformer failed for action $action: ${e.message}")
            false
        }
    }

    private fun performViaFakeService(context: Context, action: Int): Boolean {
        return try {
            val service = getOrCreateFakeService(context) ?: return false
            service.refreshConnectionForCurrentUser()
            service.performGlobalAction(action)
        } catch (e: Throwable) {
            XposedBridge.log("$TAG: FakeAccessibilityService failed for action $action: ${e.message}")
            false
        }
    }

    private fun getOrCreatePerformer(
        context: Context,
    ): AccessibilityBridgeResolver.SystemActionPerformerHandle? {
        cachedPerformer?.let { return it }

        return synchronized(this) {
            cachedPerformer?.let { return@synchronized it }
            val managerService = getOrResolveManagerService(context) ?: return@synchronized null
            AccessibilityBridgeResolver.resolveSystemActionPerformerHandle(managerService)?.also {
                cachedPerformer = it
                XposedBridge.log("$TAG: GlobalActionHelper bound to SystemActionPerformer")
            }
        }
    }

    private fun getOrCreateFakeService(context: Context): FakeAccessibilityService? {
        fakeService?.let { return it }

        return synchronized(this) {
            fakeService?.let { return@synchronized it }
            val managerService = getOrResolveManagerService(context) ?: return@synchronized null
            try {
                FakeAccessibilityService(context, managerService).also {
                    fakeService = it
                }
            } catch (e: Throwable) {
                XposedBridge.log("$TAG: Failed to create fake accessibility service: ${e.message}")
                null
            }
        }
    }

    private fun getOrResolveManagerService(context: Context): Any? {
        cachedManagerService?.let { return it }

        return try {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
            val service = resolveAccessibilityManagerService(am)
            cachedManagerService = service
            service
        } catch (e: Throwable) {
            XposedBridge.log("$TAG: Failed to resolve AccessibilityManagerService: ${e.message}")
            null
        }
    }

    private fun resolveAccessibilityManagerService(am: AccessibilityManager): Any {
        try {
            val service = XposedHelpers.getObjectField(am, "mService")
            if (service != null) return service
        } catch (_: Throwable) {
            // Fallback: try getServiceLocked
        }

        synchronized(XposedHelpers.getObjectField(am, "mLock")) {
            return XposedHelpers.callMethod(am, "getServiceLocked")
        }
    }

    /**
     * Fallback fake AccessibilityService bound to InteractionBridge's connection ID.
     */
    private class FakeAccessibilityService(
        context: Context,
        private val managerService: Any,
    ) : AccessibilityService() {

        @Volatile
        private var boundUserId: Int = -1

        init {
            val userId = AccessibilityBridgeResolver.resolveCurrentUserId(managerService)
            val connectionId = AccessibilityBridgeResolver.resolveConnectionId(managerService, userId)
            XposedHelpers.setIntField(this, "mConnectionId", connectionId)
            boundUserId = userId

            attachBaseContext(context)

            XposedBridge.log("$TAG: FakeAccessibilityService created with connectionId=$connectionId (userId=$userId)")
        }

        fun refreshConnectionForCurrentUser() {
            val currentUserId = AccessibilityBridgeResolver.resolveCurrentUserId(managerService)
            if (currentUserId == boundUserId) return

            synchronized(this) {
                val refreshedUserId = AccessibilityBridgeResolver.resolveCurrentUserId(managerService)
                if (refreshedUserId == boundUserId) return
                val connectionId = AccessibilityBridgeResolver.resolveConnectionId(managerService, refreshedUserId)
                XposedHelpers.setIntField(this, "mConnectionId", connectionId)
                boundUserId = refreshedUserId
                XposedBridge.log("$TAG: FakeAccessibilityService rebound connectionId=$connectionId (userId=$refreshedUserId)")
            }
        }

        override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) = Unit

        override fun onInterrupt() = Unit
    }
}
