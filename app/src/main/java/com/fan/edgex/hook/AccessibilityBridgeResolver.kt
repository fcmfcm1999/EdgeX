package com.fan.edgex.hook

import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Resolves the internal AccessibilityManagerService InteractionBridge connection ID
 * and fallback SystemActionPerformer across Android versions:
 * - Android 17+ (API 37+): AccessibilityManagerService#getInteractionBridge(int userId)
 * - Android 8-16 (API 26-36): AccessibilityManagerService#getInteractionBridge()
 * - Android 5-7 (API 21-25): AccessibilityManagerService#getInteractionBridgeLocked()
 * - Legacy (< API 21): AccessibilityManagerService#getQueryBridge()
 */
internal object AccessibilityBridgeResolver {

    fun resolveCurrentUserId(service: Any): Int {
        val field = findField(service.javaClass, "mCurrentUserId") ?: return 0
        return try {
            val userId = field.getInt(service)
            if (userId >= 0) userId else 0
        } catch (_: Throwable) {
            0
        }
    }

    fun resolveConnectionId(
        service: Any,
        userId: Int = resolveCurrentUserId(service),
    ): Int {
        val serviceClass = service.javaClass

        // Android 17+ (API 37+): per-user InteractionBridge
        findMethod(serviceClass, "getInteractionBridge", Integer.TYPE)?.let { method ->
            val bridge = method.invoke(service, userId)
            if (bridge != null) {
                return readIntField(bridge, "mConnectionId")
            }
        }

        // Android 8.0-16 (API 26-36): singleton InteractionBridge
        findMethod(serviceClass, "getInteractionBridge")?.let { method ->
            val bridge = method.invoke(service)
            if (bridge != null) {
                return readIntField(bridge, "mConnectionId")
            }
        }

        // Locked variants (API 21-25 or OEM builds)
        val lock = findField(serviceClass, "mLock")?.get(service)
        if (lock != null) {
            synchronized(lock) {
                findMethod(serviceClass, "getInteractionBridgeLocked", Integer.TYPE)?.let { method ->
                    val bridge = method.invoke(service, userId)
                    if (bridge != null) {
                        return readIntField(bridge, "mConnectionId")
                    }
                }

                findMethod(serviceClass, "getInteractionBridgeLocked")?.let { method ->
                    val bridge = method.invoke(service)
                    if (bridge != null) {
                        return readIntField(bridge, "mConnectionId")
                    }
                }

                findMethod(serviceClass, "getQueryBridge")?.let { method ->
                    val bridge = method.invoke(service)
                    if (bridge != null) {
                        return readIntField(bridge, "mId")
                    }
                }
            }
        }

        throw NoSuchMethodException(
            "${serviceClass.name}#getInteractionBridge(int)/getInteractionBridge()/getInteractionBridgeLocked()/getQueryBridge()"
        )
    }

    internal class SystemActionPerformerHandle(
        private val performer: Any,
        private val performMethod: Method,
    ) {
        fun perform(action: Int): Boolean {
            return (performMethod.invoke(performer, action) as? Boolean) == true
        }
    }

    fun resolveSystemActionPerformerHandle(service: Any): SystemActionPerformerHandle? {
        val performer = resolveSystemActionPerformer(service) ?: return null
        val method = findMethod(
            performer.javaClass,
            "performSystemAction",
            Integer.TYPE,
        ) ?: return null
        return SystemActionPerformerHandle(performer, method)
    }

    fun resolveSystemActionPerformer(service: Any): Any? {
        val serviceClass = service.javaClass

        findMethod(serviceClass, "getSystemActionPerformer")?.let { method ->
            val performer = runCatching { method.invoke(service) }.getOrNull()
            if (performer != null) return performer
        }

        findField(serviceClass, "mSystemActionPerformer")?.let { field ->
            val performer = runCatching { field.get(service) }.getOrNull()
            if (performer != null) return performer
        }

        return null
    }

    fun performSystemActionDirect(service: Any, action: Int): Boolean {
        return resolveSystemActionPerformerHandle(service)?.perform(action) == true
    }

    private fun readIntField(target: Any, fieldName: String): Int {
        val field = findField(target.javaClass, fieldName)
            ?: throw NoSuchFieldException("${target.javaClass.name}#$fieldName")
        return field.getInt(target)
    }

    private fun findMethod(
        startClass: Class<*>,
        name: String,
        vararg paramTypes: Class<*>,
    ): Method? {
        var current: Class<*>? = startClass
        while (current != null) {
            try {
                return current.getDeclaredMethod(name, *paramTypes).apply {
                    isAccessible = true
                }
            } catch (_: NoSuchMethodException) {
                current = current.superclass
            }
        }
        return null
    }

    private fun findField(startClass: Class<*>, name: String): Field? {
        var current: Class<*>? = startClass
        while (current != null) {
            try {
                return current.getDeclaredField(name).apply {
                    isAccessible = true
                }
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }
}
