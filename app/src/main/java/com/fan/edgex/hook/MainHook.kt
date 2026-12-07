package com.fan.edgex.hook

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.IXposedHookZygoteInit
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * Legacy Xposed API 82 entry point registered in assets/xposed_init.
 * Modern frameworks (libxposed API 101/102) load [LibXposedModule] instead.
 */
class MainHook : IXposedHookLoadPackage, IXposedHookZygoteInit {

    override fun initZygote(startupParam: IXposedHookZygoteInit.StartupParam) {
        HookBridge.installBackend(LegacyXposedBackend)
        ModuleRes.init(startupParam.modulePath)
        ScrollHook.install()
    }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        HookBridge.installBackend(LegacyXposedBackend)
        when (lpparam.packageName) {
            "android" -> SystemServerHooks.install(lpparam.classLoader)
        }
    }

    companion object {
        fun isCalledByUs(stackTrace: Array<StackTraceElement> = Throwable().stackTrace): Boolean =
            HookBridge.isCalledByUs(stackTrace)
    }
}
