package com.fan.edgex.hook

import android.util.Log
import java.lang.reflect.Member

/**
 * Framework-agnostic hook context passed to [MethodHookCallback].
 */
class HookContext(
    val member: Member,
    val thisObject: Any?,
    val args: Array<Any?>,
) {
    private var _result: Any? = null

    var result: Any?
        get() = _result
        set(value) {
            _result = value
            if (inAfterPhase) {
                resultModifiedInAfter = true
            } else {
                returnEarly = true
            }
        }

    internal var returnEarly: Boolean = false
        private set

    internal var resultModifiedInAfter: Boolean = false
        private set

    private var inAfterPhase: Boolean = false

    internal fun enterAfterPhase(proceedResult: Any?) {
        _result = proceedResult
        inAfterPhase = true
        resultModifiedInAfter = false
    }
}

interface MethodHookCallback {
    fun before(ctx: HookContext) {}
    fun after(ctx: HookContext) {}
}

interface HookBackend {
    val name: String
    fun log(message: String)
    fun hookMember(member: Member, callback: MethodHookCallback): Boolean
}

/**
 * Thin bridge decoupling EdgeX hook logic from the underlying Xposed framework
 * (libxposed API 101/102 vs legacy Xposed API 82).
 */
object HookBridge {
    private const val LOG_TAG = "EdgeX"

    @Volatile
    private var backend: HookBackend? = null

    fun installBackend(newBackend: HookBackend) {
        backend = newBackend
    }

    internal fun resetForTest() {
        backend = null
    }

    fun activeBackendName(): String = backend?.name ?: "none"

    /**
     * Check if the current call was initiated by our own code (re-entrant call).
     * Skips leading com.fan.edgex hook-dispatch frames (e.g. HookBridge / LibXposedBackend /
     * SystemServerHooks) and returns true only if com.fan.edgex appears again deeper in the
     * stack after leaving our package into framework code.
     */
    fun isCalledByUs(stackTrace: Array<StackTraceElement> = Throwable().stackTrace): Boolean {
        var leftOurPackage = false
        for (frame in stackTrace) {
            val isOurs = frame.className.startsWith("com.fan.edgex")
            if (!isOurs) {
                leftOurPackage = true
            } else if (leftOurPackage) {
                return true
            }
        }
        return false
    }

    fun log(message: String) {
        val active = backend
        if (active != null) {
            active.log(message)
        } else {
            runCatching { Log.i(LOG_TAG, message) }
        }
    }

    fun hookMethod(member: Member, callback: MethodHookCallback): Boolean {
        val active = backend ?: error("HookBridge backend not initialized")
        return active.hookMember(member, callback)
    }

    fun hookAllMethods(clazz: Class<*>, methodName: String, callback: MethodHookCallback): Int {
        var count = 0
        for (method in clazz.declaredMethods) {
            if (method.name == methodName) {
                if (hookMethod(method, callback)) {
                    count++
                }
            }
        }
        return count
    }

    fun findAndHookMethod(
        clazz: Class<*>,
        methodName: String,
        vararg parameterTypes: Any,
        callback: MethodHookCallback,
    ): Boolean {
        val method = ReflectHelper.findMethodExact(clazz, methodName, *parameterTypes)
        return hookMethod(method, callback)
    }

    fun findAndHookConstructor(
        clazz: Class<*>,
        vararg parameterTypes: Any,
        callback: MethodHookCallback,
    ): Boolean {
        val ctor = ReflectHelper.findConstructorExact(clazz, *parameterTypes)
        return hookMethod(ctor, callback)
    }
}
