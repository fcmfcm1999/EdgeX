package com.fan.edgex.hook

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.fan.edgex.BuildConfig

object ModuleRes {
    @Volatile
    private var res: Resources? = null

    fun init(modulePath: String) {
        initFromApkPath(modulePath)
    }

    @Suppress("DEPRECATION")
    fun initFromApkPath(apkPath: String) {
        if (apkPath.isBlank()) return
        runCatching {
            val assetManager = AssetManager::class.java.getDeclaredConstructor().newInstance()
            ReflectHelper.callMethod(assetManager, "addAssetPath", apkPath)
            val systemRes = Resources.getSystem()
            res = Resources(assetManager, systemRes.displayMetrics, systemRes.configuration)
        }.onFailure {
            HookBridge.log("EdgeX: ModuleRes.initFromApkPath failed: ${it.message}")
        }
    }

    fun initFromContext(context: Context) {
        runCatching {
            val moduleContext = context.createPackageContext(BuildConfig.APPLICATION_ID, 0)
            res = moduleContext.resources
        }.onFailure {
            HookBridge.log("EdgeX: ModuleRes.initFromContext failed: ${it.message}")
        }
    }

    fun getString(@StringRes id: Int, vararg args: Any?): String {
        val r = res ?: return ""
        return try {
            val raw = r.getString(id)
            if (args.isEmpty()) raw else String.format(raw, *args)
        } catch (_: Exception) {
            ""
        }
    }

    @Suppress("DEPRECATION")
    fun getDrawable(@DrawableRes id: Int, tint: Int = Color.WHITE): Drawable? {
        val r = res ?: return null
        return try {
            r.getDrawable(id, null)?.also { it.setTint(tint) }
        } catch (_: Exception) {
            null
        }
    }
}
