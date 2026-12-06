package com.fan.edgex.hook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Base64
import android.util.LruCache
import com.fan.edgex.config.MultiActionIconCodec
import com.fan.edgex.config.MultiActionStore

internal object HookMultiActionIconLoader {
    private val customIconCache = LruCache<String, Bitmap>(32)

    fun load(
        context: Context,
        multiActionId: String,
        resolveConfig: (String) -> String,
    ): Drawable? {
        val iconRef = resolveConfig(MultiActionStore.iconKey(multiActionId))
        if (iconRef.isBlank()) return null

        MultiActionIconCodec.extractAppPackage(iconRef)?.let { pkg ->
            return runCatching { context.packageManager.getApplicationIcon(pkg).mutate() }.getOrNull()
        }

        val payload = resolveConfig(MultiActionStore.iconDataKey(multiActionId))
        val base64Data = MultiActionIconCodec.extractBase64(iconRef, payload) ?: return null
        val cached = customIconCache.get(payload)?.takeUnless { it.isRecycled }
        val bitmap = cached ?: runCatching {
            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()?.also { decoded ->
            customIconCache.put(payload, decoded)
        } ?: return null

        return BitmapDrawable(context.resources, bitmap)
    }
}
