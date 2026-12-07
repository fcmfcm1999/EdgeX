package com.fan.edgex.hook

import android.content.pm.ApplicationInfo
import com.fan.edgex.BuildConfig

/**
 * Suppresses Android 10+ synthetic App Info launcher icons (android.app.AppDetailsActivity)
 * for EdgeX when the user disables LauncherAlias via the "Hide desktop icon" setting.
 *
 * When LauncherAlias is enabled, LauncherAppsService returns the real launcher activity and
 * never relies on synthetic fallback entries. When LauncherAlias is disabled, returning
 * false/null here removes the fallback App Info icon completely from the launcher.
 */
object LauncherIconHideHook {
    private const val TAG = "EdgeX"
    private const val LAUNCHER_APPS_IMPL_CLASS =
        "com.android.server.pm.LauncherAppsService\$LauncherAppsImpl"

    internal fun shouldSuppressSyntheticActivity(
        packageName: String?,
        targetPackageName: String = BuildConfig.APPLICATION_ID,
    ): Boolean = packageName == targetPackageName

    fun install(classLoader: ClassLoader) {
        val launcherAppsImpl = ReflectHelper.findClassIfExists(LAUNCHER_APPS_IMPL_CLASS, classLoader)
        if (launcherAppsImpl == null) {
            HookBridge.log("$TAG: $LAUNCHER_APPS_IMPL_CLASS not found")
            return
        }

        val shouldShowHooks = runCatching {
            HookBridge.hookAllMethods(
                launcherAppsImpl,
                "shouldShowSyntheticActivity",
                object : MethodHookCallback {
                    override fun before(ctx: HookContext) {
                        val appInfo = ctx.args.firstOrNull { it is ApplicationInfo } as? ApplicationInfo
                            ?: return
                        if (shouldSuppressSyntheticActivity(appInfo.packageName)) {
                            ctx.result = false
                        }
                    }
                },
            )
        }.onFailure {
            HookBridge.log("$TAG: Failed to hook shouldShowSyntheticActivity: ${it.message}")
        }.getOrNull()

        val hiddenInfoHooks = runCatching {
            HookBridge.hookAllMethods(
                launcherAppsImpl,
                "getHiddenAppActivityInfo",
                object : MethodHookCallback {
                    override fun before(ctx: HookContext) {
                        val packageName = ctx.args.firstOrNull { it is String } as? String
                            ?: return
                        if (shouldSuppressSyntheticActivity(packageName)) {
                            ctx.result = null
                        }
                    }
                },
            )
        }.onFailure {
            HookBridge.log("$TAG: Failed to hook getHiddenAppActivityInfo: ${it.message}")
        }.getOrNull()

        HookBridge.log(
            "$TAG: LauncherIconHideHook installed (shouldShow=${shouldShowHooks ?: 0}, hiddenInfo=${hiddenInfoHooks ?: 0})"
        )
    }
}
