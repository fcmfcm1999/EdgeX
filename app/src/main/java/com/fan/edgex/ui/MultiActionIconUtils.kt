package com.fan.edgex.ui

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Base64
import android.widget.ImageView
import com.fan.edgex.R
import com.fan.edgex.config.MultiActionIconCodec
import com.fan.edgex.config.MultiActionStore
import com.fan.edgex.config.configPrefs
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

object MultiActionIconUtils {
    const val PREFIX_APP = MultiActionIconCodec.PREFIX_APP
    const val PREFIX_CUSTOM = MultiActionIconCodec.PREFIX_CUSTOM
    private const val HOOK_ICON_MAX_PX = 128
    private const val HOOK_ICON_WEBP_QUALITY = 85

    fun resolveDrawable(context: Context, iconRef: String): Drawable? = when {
        iconRef.startsWith(PREFIX_APP) -> loadAppIcon(context, iconRef.removePrefix(PREFIX_APP))
        iconRef.startsWith(PREFIX_CUSTOM) -> {
            val bmp = loadCustomBitmap(context, iconRef.removePrefix(PREFIX_CUSTOM))
            bmp?.let { BitmapDrawable(context.resources, it) }
        }
        else -> null
    }

    fun loadAppIcon(context: Context, packageName: String): Drawable? {
        return try {
            context.packageManager.getApplicationIcon(packageName)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    private fun loadCustomBitmap(context: Context, filename: String): Bitmap? {
        val file = File(context.filesDir, "multi_action_icons/$filename")
        return if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
    }

    fun syncCustomIconData(context: Context) {
        val prefs = context.configPrefs()
        val actions = MultiActionStore.getAll(prefs)
        if (actions.isEmpty()) return

        var hasChanges = false
        val editor = prefs.edit()
        for (action in actions) {
            val dataKey = MultiActionStore.iconDataKey(action.id)
            val existingPayload = prefs.getString(dataKey, null)
            val filename = MultiActionIconCodec.extractCustomFilename(action.iconRef)
            if (filename == null) {
                if (existingPayload != null) {
                    editor.remove(dataKey)
                    hasChanges = true
                }
                continue
            }
            if (MultiActionIconCodec.matchesFilename(existingPayload, filename)) continue

            val encoded = encodeCustomIconForHook(context, filename)
            if (encoded != null) {
                editor.putString(dataKey, MultiActionIconCodec.encodePayload(filename, encoded))
                hasChanges = true
            } else if (existingPayload != null) {
                editor.remove(dataKey)
                hasChanges = true
            }
        }
        if (hasChanges) {
            editor.commit()
        }
    }

    private fun encodeCustomIconForHook(context: Context, filename: String): String? {
        val file = File(context.filesDir, "multi_action_icons/$filename")
        if (!file.isFile || !file.canRead()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sampleSize = 1
            while (max(srcW / sampleSize, srcH / sampleSize) > HOOK_ICON_MAX_PX * 2) {
                sampleSize *= 2
            }
            val decoded = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sampleSize },
            ) ?: return null

            val prepared = prepareSquareIconBitmap(decoded, HOOK_ICON_MAX_PX)
            if (prepared !== decoded) {
                decoded.recycle()
            }
            val bytes = ByteArrayOutputStream().use { out ->
                prepared.compress(Bitmap.CompressFormat.WEBP_LOSSY, HOOK_ICON_WEBP_QUALITY, out)
                out.toByteArray()
            }
            prepared.recycle()
            if (bytes.isEmpty()) null else Base64.encodeToString(bytes, Base64.NO_WRAP)
        }.getOrNull()
    }

    private fun prepareSquareIconBitmap(source: Bitmap, maxSize: Int): Bitmap {
        val w = source.width
        val h = source.height
        val targetSize = max(w, h).coerceAtMost(maxSize).coerceAtLeast(1)
        val scale = targetSize.toFloat() / max(w, h).toFloat()
        val drawW = (w * scale).roundToInt().coerceAtLeast(1)
        val drawH = (h * scale).roundToInt().coerceAtLeast(1)
        val left = (targetSize - drawW) / 2f
        val top = (targetSize - drawH) / 2f

        val output = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(
            source,
            Rect(0, 0, w, h),
            RectF(left, top, left + drawW, top + drawH),
            paint,
        )
        return output
    }

    fun saveCustomIconFromUri(context: Context, uri: Uri): String? {
        val iconDir = File(context.filesDir, "multi_action_icons")
        iconDir.mkdirs()
        val filename = "${UUID.randomUUID()}.png"
        val file = File(iconDir, filename)
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            filename
        }.getOrNull()
    }

    fun deleteIfCustom(context: Context, iconRef: String) {
        if (!iconRef.startsWith(PREFIX_CUSTOM)) return
        File(context.filesDir, "multi_action_icons/${iconRef.removePrefix(PREFIX_CUSTOM)}").delete()
    }

    /**
     * Apply iconRef to an ImageView sitting inside a themed circle background.
     * - Default (empty): shows ic_multi_action with white tint
     * - App/Custom: shows the actual drawable with no tint so colors are preserved
     */
    fun applyTo(context: Context, imageView: ImageView, iconRef: String) {
        val drawable = if (iconRef.isNotEmpty()) resolveDrawable(context, iconRef) else null
        if (drawable != null) {
            imageView.setImageDrawable(drawable)
            imageView.imageTintList = null
            imageView.clearColorFilter()
        } else {
            imageView.setImageResource(R.drawable.ic_multi_action)
            imageView.imageTintList =
                android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
        }
    }
}
