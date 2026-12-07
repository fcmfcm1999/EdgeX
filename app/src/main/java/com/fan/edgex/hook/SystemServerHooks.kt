package com.fan.edgex.hook

import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import com.fan.edgex.config.ModuleActivationState
import java.lang.reflect.Method

/**
 * Framework-agnostic system_server hook installation shared by both
 * LibXposedModule (API 101/102) and MainHook (legacy API 82).
 */
object SystemServerHooks {
    private const val TAG = "EdgeX"

    fun install(classLoader: ClassLoader) {
        PremiumPluginLoader.tryLoad()
        LauncherIconHideHook.install(classLoader)
        hookInputManager(classLoader)
    }

    private fun notifyModuleLoaded(context: android.content.Context) {
        runCatching {
            context.sendBroadcast(ModuleActivationState.responseIntent(System.currentTimeMillis()))
        }.onFailure {
            HookBridge.log("$TAG: Failed to notify module loaded: ${it.message}")
        }
    }

    /**
     * Hook InputManagerService.filterInputEvent in system_server
     * to intercept touch events at the input pipeline level.
     *
     * Also enables InputFilter via nativeSetInputFilterEnabled so that
     * the native InputDispatcher actually calls filterInputEvent.
     */
    private fun hookInputManager(classLoader: ClassLoader) {
        try {
            val inputManagerService = ReflectHelper.findClass(
                "com.android.server.input.InputManagerService", classLoader
            )

            // Hook interceptKeyBeforeQueueing for:
            // 1) Power key interception (PhoneWindowManager strips ACTION_PASS_TO_USER here, so
            //    KEYCODE_POWER never reaches filterInputEvent or interceptKeyBeforeDispatching).
            // 2) Screen-off hardware key interception (Volume keys while non-interactive).
            val beforeQueueingHook = object : MethodHookCallback {
                override fun before(ctx: HookContext) {
                    if (HookBridge.isCalledByUs()) return

                    val keyEvent = ctx.args[0] as? KeyEvent ?: return
                    val policyFlags = if (ctx.args.size > 1 && ctx.args[1] is Int) {
                        ctx.args[1] as Int
                    } else {
                        0
                    }
                    val thisObj = ctx.thisObject ?: return
                    val context = ReflectHelper.getObjectField(thisObj, "mContext")
                        as android.content.Context
                    val consumed = GestureManager.handleKeyEvent(
                        event = keyEvent,
                        context = context,
                        policyFlags = policyFlags,
                        source = KeyInterceptionPath.QUEUEING,
                    )
                    if (consumed) {
                        // Return 0 (no ACTION_PASS_TO_USER, no ACTION_WAKE_UP) to consume the event
                        // before KeyGestureController and PhoneWindowManager handle it.
                        ctx.result = 0
                    }
                }
            }

            var hookedBeforeQueueing = false
            try {
                HookBridge.findAndHookMethod(
                    inputManagerService, "interceptKeyBeforeQueueing",
                    KeyEvent::class.java,
                    Int::class.javaPrimitiveType!!,
                    callback = beforeQueueingHook
                )
                hookedBeforeQueueing = true
            } catch (t: Throwable) {
                HookBridge.log("$TAG: interceptKeyBeforeQueueing direct hook failed: ${t.message}")
            }

            if (!hookedBeforeQueueing) {
                for (m: Method in inputManagerService.declaredMethods) {
                    if (m.name == "interceptKeyBeforeQueueing") {
                        try {
                            HookBridge.hookMethod(m, beforeQueueingHook)
                            hookedBeforeQueueing = true
                            break
                        } catch (t: Throwable) {
                            HookBridge.log("$TAG: interceptKeyBeforeQueueing reflection hook failed: ${t.message}")
                        }
                    }
                }
            }

            if (!hookedBeforeQueueing) {
                HookBridge.log("$TAG: ERROR - Failed to hook interceptKeyBeforeQueueing")
            }

            // Hook interceptKeyBeforeDispatching for screen-on non-power key event interception
            // This is the primary method called by the input dispatcher for volume/other key events
            try {
                HookBridge.findAndHookMethod(
                    inputManagerService, "interceptKeyBeforeDispatching",
                    "android.os.IBinder",
                    KeyEvent::class.java,
                    Int::class.javaPrimitiveType!!,
                    callback = object : MethodHookCallback {
                        override fun before(ctx: HookContext) {
                            // Check if this is our own injected event
                            if (HookBridge.isCalledByUs()) {
                                return  // Let original method handle it
                            }

                            val keyEvent = ctx.args[1] as KeyEvent
                            // Power key is handled exclusively in interceptKeyBeforeQueueing
                            if (keyEvent.keyCode == KeyEvent.KEYCODE_POWER) return

                            // Process key through KeyManager
                            val thisObj = ctx.thisObject ?: return
                            val context = ReflectHelper.getObjectField(thisObj, "mContext") as android.content.Context
                            val consumed = GestureManager.handleKeyEvent(keyEvent, context)
                            if (consumed) {
                                // Return non-zero to consume the key (prevent system handling)
                                ctx.result = -1L
                            }
                        }
                    }
                )
            } catch (t: Throwable) {
                HookBridge.log("$TAG: interceptKeyBeforeDispatching hook failed: ${t.message}")
            }

            // 2) Hook filterInputEvent to intercept touch and non-power key events
            val hook = object : MethodHookCallback {
                override fun before(ctx: HookContext) {
                    if (HookBridge.isCalledByUs()) return

                    val event = ctx.args[0] as InputEvent
                    val thisObj = ctx.thisObject ?: return
                    val context = ReflectHelper.getObjectField(thisObj, "mContext")
                        as android.content.Context

                    when (event) {
                        is MotionEvent -> {
                            if (GestureManager.handleMotionEvent(event, context)) {
                                ctx.result = false
                            }
                        }
                        is KeyEvent -> {
                            // Power key is handled exclusively in interceptKeyBeforeQueueing
                            if (event.keyCode == KeyEvent.KEYCODE_POWER) return
                            val policyFlags = if (ctx.args.size > 1 && ctx.args[1] is Int) {
                                ctx.args[1] as Int
                            } else {
                                0
                            }
                            if (GestureManager.handleKeyEvent(event, context, policyFlags)) {
                                ctx.result = false
                            }
                        }
                    }
                }
            }

            var hooked = false

            // Attempt 1: filterInputEvent(InputEvent, int)
            if (!hooked) {
                try {
                    HookBridge.findAndHookMethod(
                        inputManagerService, "filterInputEvent",
                        InputEvent::class.java, Int::class.javaPrimitiveType!!,
                        callback = hook
                    )
                    hooked = true
                } catch (_: Throwable) {
                }
            }

            // Attempt 2: filterInputEvent(InputEvent)
            if (!hooked) {
                try {
                    HookBridge.findAndHookMethod(
                        inputManagerService, "filterInputEvent",
                        InputEvent::class.java,
                        callback = hook
                    )
                    hooked = true
                } catch (_: Throwable) {
                }
            }

            // Attempt 3: Reflective fallback
            if (!hooked) {
                for (m: Method in inputManagerService.declaredMethods) {
                    if (m.name == "filterInputEvent") {
                        try {
                            HookBridge.hookMethod(m, hook)
                            hooked = true
                            break
                        } catch (t: Throwable) {
                            HookBridge.log("$TAG: Reflection hook failed: ${t.message}")
                        }
                    }
                }
            }

            if (!hooked) {
                HookBridge.log("$TAG: ERROR - Failed to hook filterInputEvent with any method signature")
            }

            // 2) Enable InputFilter so native InputDispatcher calls filterInputEvent
            enableInputFilter(inputManagerService, classLoader)
            UniversalCopyManager.installHooks(classLoader)
            ClipboardHook.installHook(classLoader)

        } catch (t: Throwable) {
            HookBridge.log("$TAG: Error during InputManagerService hook: ${t.message}")
        }
    }

    /**
     * Enable InputFilter so that the native InputDispatcher calls filterInputEvent.
     * Without this, filterInputEvent is never invoked because InputFilterEnabled defaults to false.
     *
     * Android 16+: NativeInputManagerService$NativeImpl.setInputFilterEnabled(boolean)
     * Legacy:      InputManagerService.nativeSetInputFilterEnabled(long, boolean)
     */
    private fun enableInputFilter(inputManagerService: Class<*>, classLoader: ClassLoader) {
        // Store mNative reference to enable filter after InputManagerService is instantiated
        var mNativeInstance: Any? = null
        var inputManagerServiceInstance: Any? = null

        // Hook setInputFilter: when a real filter is set (e.g. accessibility service),
        // our fake filter is not needed. When the real filter is removed (set to null),
        // re-register our fake filter so filterInputEvent keeps firing.
        try {
            HookBridge.findAndHookMethod(
                inputManagerService, "setInputFilter",
                "android.view.IInputFilter",
                callback = object : MethodHookCallback {
                    override fun after(ctx: HookContext) {
                        val thisObj = ctx.thisObject ?: return
                        if (ctx.args[0] == null) {
                            registerFakeInputFilter(thisObj, inputManagerService.classLoader!!)
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            HookBridge.log("$TAG: Failed to hook setInputFilter: ${t.message}")
        }

        // Android 16+: NativeInputManagerService$NativeImpl
        try {
            val nativeImplClass = ReflectHelper.findClass(
                "com.android.server.input.NativeInputManagerService\$NativeImpl",
                classLoader
            )

            // Force InputFilter always enabled — prevents accessibility/system from disabling it
            HookBridge.findAndHookMethod(
                nativeImplClass, "setInputFilterEnabled",
                Boolean::class.javaPrimitiveType!!,
                callback = object : MethodHookCallback {
                    override fun before(ctx: HookContext) {
                        ctx.args[0] = true
                    }
                }
            )

            // Hook InputManagerService constructor to get mNative field reference
            HookBridge.findAndHookConstructor(
                inputManagerService,
                android.content.Context::class.java,
                callback = object : MethodHookCallback {
                    override fun after(ctx: HookContext) {
                        val thisObj = ctx.thisObject ?: return
                        inputManagerServiceInstance = thisObj
                        mNativeInstance = ReflectHelper.getObjectField(thisObj, "mNative")
                    }
                }
            )

            // Hook start() to enable InputFilter after native layer is ready
            HookBridge.findAndHookMethod(
                inputManagerService, "start",
                callback = object : MethodHookCallback {
                    override fun after(ctx: HookContext) {
                        try {
                            val thisObj = ctx.thisObject ?: return
                            val context = ReflectHelper.getObjectField(thisObj, "mContext")
                                as android.content.Context
                            ModuleRes.initFromContext(context)
                            GestureManager.initSystemServer(context)
                            PremiumPluginLoader.verifyDeviceBinding(context)
                            notifyModuleLoaded(context)
                        } catch (t: Throwable) {
                            HookBridge.log("$TAG: Failed to initialize GestureManager in start(): ${t.message}")
                        }

                        try {
                            val native = mNativeInstance
                            if (native != null) {
                                ReflectHelper.callMethod(native, "setInputFilterEnabled", true)
                            } else {
                                HookBridge.log("$TAG: mNative is null at start(), cannot enable InputFilter")
                            }
                        } catch (t: Throwable) {
                            HookBridge.log("$TAG: Failed to enable InputFilter in start(): ${t.message}")
                        }

                        // Register a fake IInputFilter only if no filter is already active.
                        // On physical devices, accessibility services register their own
                        // IInputFilter which already activates the filterInputEvent path.
                        // On AVD (no accessibility services), no filter is ever registered,
                        // so filterInputEvent is never called without this.
                        val ims = inputManagerServiceInstance
                        if (ims != null) {
                            val existingFilter = try {
                                ReflectHelper.getObjectField(ims, "mInputFilter")
                            } catch (_: Throwable) { null }
                            if (existingFilter == null) {
                                registerFakeInputFilter(ims, classLoader)
                            }
                        }
                    }
                }
            )

            return
        } catch (_: Throwable) {
        }

        // Legacy: nativeSetInputFilterEnabled(long ptr, boolean enable)
        try {
            val nativeMethod = inputManagerService.getDeclaredMethod(
                "nativeSetInputFilterEnabled",
                Long::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            )
            nativeMethod.isAccessible = true

            HookBridge.hookMethod(nativeMethod, object : MethodHookCallback {
                override fun before(ctx: HookContext) {
                    ctx.args[ctx.args.size - 1] = true
                }
            })

            HookBridge.findAndHookMethod(
                inputManagerService, "start",
                callback = object : MethodHookCallback {
                    override fun after(ctx: HookContext) {
                        val thisObj = ctx.thisObject ?: return
                        try {
                            val context = ReflectHelper.getObjectField(thisObj, "mContext")
                                as android.content.Context
                            ModuleRes.initFromContext(context)
                            GestureManager.initSystemServer(context)
                            PremiumPluginLoader.verifyDeviceBinding(context)
                            notifyModuleLoaded(context)
                        } catch (t: Throwable) {
                            HookBridge.log("$TAG: Failed to initialize GestureManager in start(): ${t.message}")
                        }

                        try {
                            val ptr = ReflectHelper.getLongField(thisObj, "mPtr")
                            nativeMethod.invoke(null, ptr, true)
                        } catch (t: Throwable) {
                            HookBridge.log("$TAG: Legacy InputFilter enable failed: ${t.message}")
                        }
                    }
                }
            )

        } catch (t: Throwable) {
            HookBridge.log("$TAG: All InputFilter enable approaches failed: ${t.message}")
        }
    }

    /**
     * Register a fake IInputFilter so the native InputDispatcher activates the Java
     * filterInputEvent path. Without a registered IInputFilter, filterInputEvent is
     * never called even when InputFilterEnabled=true (happens on AVD with no
     * accessibility services active).
     *
     * The filter immediately forwards every event via IInputFilterHost.sendInputEvent
     * to avoid blocking dispatch. Our InputManagerService.filterInputEvent hook
     * observes each event for gesture detection before this forwarding happens.
     */
    private fun registerFakeInputFilter(imsInstance: Any, classLoader: ClassLoader) {
        try {
            val iInputFilterClass = ReflectHelper.findClass("android.view.IInputFilter", classLoader)
            val iInputFilterHostClass = ReflectHelper.findClass("android.view.IInputFilterHost", classLoader)
            val sendInputEvent = iInputFilterHostClass.getMethod(
                "sendInputEvent",
                android.view.InputEvent::class.java,
                Int::class.javaPrimitiveType
            )

            var hostRef: Any? = null

            val filterProxy = java.lang.reflect.Proxy.newProxyInstance(
                classLoader,
                arrayOf(iInputFilterClass),
                java.lang.reflect.InvocationHandler { _, method, args ->
                    when (method.name) {
                        "install" -> {
                            hostRef = args?.get(0)
                        }
                        "filterInputEvent" -> {
                            val host = hostRef
                            val event = args?.get(0) as? android.view.InputEvent
                            val policyFlags = args?.get(1) as? Int ?: 0
                            if (host != null && event != null) {
                                try {
                                    sendInputEvent.invoke(host, event, policyFlags)
                                } catch (e: Exception) {
                                    HookBridge.log("$TAG: sendInputEvent failed: ${e.message}")
                                }
                            }
                        }
                        "asBinder" -> return@InvocationHandler android.os.Binder()
                        else -> null
                    }
                    null
                }
            )

            ReflectHelper.callMethod(imsInstance, "setInputFilter", filterProxy)
        } catch (e: Exception) {
            HookBridge.log("$TAG: registerFakeInputFilter failed: ${e.message}")
            e.printStackTrace()
        }
    }
}
