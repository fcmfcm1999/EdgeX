package com.fan.edgex.utils

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.fan.edgex.config.AppConfig
import com.fan.edgex.config.getConfigBool

object LauncherIconController {
    const val LAUNCHER_ALIAS_CLASS_NAME = "com.fan.edgex.ui.LauncherAlias"

    fun componentName(context: Context): ComponentName =
        ComponentName(context.packageName, LAUNCHER_ALIAS_CLASS_NAME)

    internal fun targetComponentState(hidden: Boolean): Int =
        if (hidden) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }

    internal fun isComponentHidden(state: Int): Boolean =
        state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    fun isHidden(context: Context): Boolean =
        isComponentHidden(context.packageManager.getComponentEnabledSetting(componentName(context)))

    fun setHidden(context: Context, hidden: Boolean) {
        val targetState = targetComponentState(hidden)
        val component = componentName(context)
        val pm = context.packageManager
        if (pm.getComponentEnabledSetting(component) == targetState) return
        pm.setComponentEnabledSetting(
            component,
            targetState,
            PackageManager.DONT_KILL_APP,
        )
    }

    fun syncFromConfig(context: Context) {
        val hidden = context.getConfigBool(AppConfig.HIDE_LAUNCHER_ICON)
        if (isHidden(context) != hidden) {
            setHidden(context, hidden)
        }
    }
}
