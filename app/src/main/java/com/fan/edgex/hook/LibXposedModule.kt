package com.fan.edgex.hook

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Executable
import java.lang.reflect.Member

/**
 * Modern libxposed API 101/102 entry point registered in META-INF/xposed/java_init.list.
 * Must not reference any de.robv.android.xposed.* classes (forbidden on targetApiVersion=102).
 */
class LibXposedModule : XposedModule() {

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        HookBridge.installBackend(LibXposedBackend(this))
        runCatching {
            ModuleRes.initFromApkPath(moduleApplicationInfo.sourceDir)
        }.onFailure {
            HookBridge.log("EdgeX: ModuleRes.initFromApkPath failed: ${it.message}")
        }
        HookBridge.log(
            "EdgeX: LibXposedModule loaded (api=$apiVersion, framework=$frameworkName $frameworkVersion, " +
                "process=${param.processName}, systemServer=${param.isSystemServer})"
        )
    }

    override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        SystemServerHooks.install(param.classLoader)
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.isFirstPackage) {
            ScrollHook.install()
        }
    }
}

internal class LibXposedBackend(
    private val xposed: XposedInterface,
) : HookBackend {
    override val name: String = "libxposed-api-${xposed.apiVersion}"

    override fun log(message: String) {
        xposed.log(Log.INFO, "EdgeX", message)
    }

    override fun hookMember(member: Member, callback: MethodHookCallback): Boolean {
        val executable = member as? Executable ?: return false
        xposed.hook(executable).intercept { chain ->
            val origArgs = chain.args
            val mutableArgs = Array<Any?>(origArgs.size) { origArgs[it] }
            val ctx = HookContext(
                member = executable,
                thisObject = chain.thisObject,
                args = mutableArgs,
            )
            callback.before(ctx)
            if (ctx.returnEarly) {
                return@intercept ctx.result
            }
            var argsChanged = false
            for (i in origArgs.indices) {
                if (origArgs[i] !== mutableArgs[i]) {
                    argsChanged = true
                    break
                }
            }
            val proceedResult = if (argsChanged) {
                chain.proceed(mutableArgs)
            } else {
                chain.proceed()
            }
            ctx.enterAfterPhase(proceedResult)
            callback.after(ctx)
            ctx.result
        }
        return true
    }
}
