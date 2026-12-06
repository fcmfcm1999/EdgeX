package com.fan.edgex.hook

import android.content.pm.ApplicationInfo
import com.fan.edgex.BuildConfig
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers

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
        val launcherAppsImpl = XposedHelpers.findClassIfExists(LAUNCHER_APPS_IMPL_CLASS, classLoader)
        if (launcherAppsImpl == null) {
            XposedBridge.log("$TAG: $LAUNCHER_APPS_IMPL_CLASS not found")
            return
        }

        val shouldShowHooks = runCatching {
            XposedBridge.hookAllMethods(
                launcherAppsImpl,
                "shouldShowSyntheticActivity",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val appInfo = param.args.firstOrNull { it is ApplicationInfo } as? ApplicationInfo
                            ?: return
                        if (shouldSuppressSyntheticActivity(appInfo.packageName)) {
                            param.result = false
                        }
                    }
                },
            )
        }.onFailure {
            XposedBridge.log("$TAG: Failed to hook shouldShowSyntheticActivity: ${it.message}")
        }.getOrNull()

        val hiddenInfoHooks = runCatching {
            XposedBridge.hookAllMethods(
                launcherAppsImpl,
                "getHiddenAppActivityInfo",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val packageName = param.args.firstOrNull { it is String } as? String
                            ?: return
                        if (shouldSuppressSyntheticActivity(packageName)) {
                            param.result = null
                        }
                    }
                },
            )
        }.onFailure {
            XposedBridge.log("$TAG: Failed to hook getHiddenAppActivityInfo: ${it.message}")
        }.getOrNull()

        XposedBridge.log(
            "$TAG: LauncherIconHideHook installed (shouldShow=${shouldShowHooks?.size ?: 0}, hiddenInfo=${hiddenInfoHooks?.size ?: 0})"
        )
    }
}
