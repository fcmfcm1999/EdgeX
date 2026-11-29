package com.fan.edgex.config

import android.content.Context
import com.fan.edgex.BuildConfig
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties

object HookConfigSnapshot {
    val ACTION_CONFIG_CHANGED = "${BuildConfig.APPLICATION_ID}.ACTION_CONFIG_CHANGED"
    val ACTION_CONFIG_SNAPSHOT_REQUEST = "${BuildConfig.APPLICATION_ID}.ACTION_CONFIG_SNAPSHOT_REQUEST"
    val ACTION_EXECUTE_ACTION = "${BuildConfig.APPLICATION_ID}.ACTION_EXECUTE_ACTION"
    val ACTION_HOOK_STATUS_REQUEST = "${BuildConfig.APPLICATION_ID}.ACTION_HOOK_STATUS_REQUEST"
    val ACTION_HOOK_STATUS_RESPONSE = "${BuildConfig.APPLICATION_ID}.ACTION_HOOK_STATUS_RESPONSE"
    val ACTION_EDGE_LIGHTING = "${BuildConfig.APPLICATION_ID}.ACTION_EDGE_LIGHTING"
    val ACTION_EDGE_LIGHTING_DISMISS = "${BuildConfig.APPLICATION_ID}.ACTION_EDGE_LIGHTING_DISMISS"
    val ACTION_BACKGROUND_UPDATE_CHECK = "${BuildConfig.APPLICATION_ID}.ACTION_BACKGROUND_UPDATE_CHECK"
    val ACTION_SHOW_UPDATE_NOTIFICATION = "${BuildConfig.APPLICATION_ID}.ACTION_SHOW_UPDATE_NOTIFICATION"
    val ACTION_CANCEL_UPDATE_NOTIFICATION = "${BuildConfig.APPLICATION_ID}.ACTION_CANCEL_UPDATE_NOTIFICATION"
    val ACTION_SKIP_UPDATE_VERSION = "${BuildConfig.APPLICATION_ID}.ACTION_SKIP_UPDATE_VERSION"
    const val EXTRA_EDGE_LIGHTING_NOTIFICATION_KEY = "edge_lighting_notification_key"
    const val EXTRA_UPDATE_KIND = "update_kind"
    const val UPDATE_KIND_APP = "app"
    const val UPDATE_KIND_DEX = "dex"
    const val EXTRA_UPDATE_TAG = "update_tag"
    const val EXTRA_UPDATE_VERSION = "update_version"
    const val EXTRA_UPDATE_BODY = "update_body"
    const val EXTRA_UPDATE_URL = "update_url"
    const val EXTRA_UPDATE_TITLE = "update_title"
    const val EXTRA_UPDATE_SUMMARY = "update_summary"
    const val EXTRA_UPDATE_BIG_TEXT = "update_big_text"
    const val EXTRA_UPDATE_FORCE = "update_force"
    const val EXTRA_DEX_HASH_PREFIX = "dex_hash_prefix"
    const val EXTRA_DEX_API_VERSION = "dex_api_version"
    const val EXTRA_KEYS = "keys"
    const val EXTRA_VALUES = "values"
    const val EXTRA_FULL_SNAPSHOT = "full_snapshot"
    const val EXTRA_ACTION_CODE = "action_code"
    const val EXTRA_HOOK_ACTIVE_AT = "hook_active_at"
    const val EXTRA_EDGE_LIGHTING_COLOR = "color"
    const val EXTRA_EDGE_LIGHTING_DURATION_MS = "duration_ms"

    private const val SNAPSHOT_FILE = "hook_config.properties"
    private const val TEMP_FILE = "$SNAPSHOT_FILE.tmp"
    private const val KEY_VERSION = "__version"
    private const val VERSION = "1"

    fun snapshotFileForHook(): File =
        systemSnapshotFile().takeIf { it.isFile && it.canRead() }
            ?: File("/data/user_de/0/${BuildConfig.APPLICATION_ID}/files/$SNAPSHOT_FILE")

    fun writeFromPreferences(context: Context): Boolean {
        val prefs = context.configPrefs()
        val values = prefs.all.mapValues { (_, value) -> value?.toString() ?: "" }
        return write(context, valuesForHook(values))
    }

    fun readFromHookFile(): Map<String, String> =
        read(snapshotFileForHook())

    fun readFromContext(context: Context): Map<String, String> =
        read(snapshotFile(context))

    fun writeForHook(values: Map<String, String>): Boolean =
        write(systemSnapshotFile(), valuesForHook(values))

    fun isHookRuntimeKey(key: String): Boolean =
        key != KEY_VERSION && !key.endsWith("_label")

    private fun write(context: Context, values: Map<String, String>): Boolean {
        return write(snapshotFile(context), values)
    }

    private fun write(file: File, values: Map<String, String>): Boolean {
        return runCatching {
            file.parentFile?.mkdirs()

            val properties = Properties()
            properties.setProperty(KEY_VERSION, VERSION)
            values.forEach { (key, value) ->
                properties.setProperty(key, value)
            }

            val temp = File(file.parentFile, TEMP_FILE)
            FileOutputStream(temp).use { out ->
                properties.store(out, "EdgeX hook config snapshot")
                out.fd.sync()
            }
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
            makeHookReadable(file)
            true
        }.getOrDefault(false)
    }

    private fun read(file: File): Map<String, String> {
        if (!file.isFile || !file.canRead()) return emptyMap()
        return runCatching {
            val properties = Properties()
            FileInputStream(file).use(properties::load)
            properties.stringPropertyNames()
                .filter(::isHookRuntimeKey)
                .associateWith { properties.getProperty(it, "") }
        }.getOrDefault(emptyMap())
    }

    private fun valuesForHook(values: Map<String, String>): Map<String, String> =
        values.filterKeys(::isHookRuntimeKey)

    private fun snapshotFile(context: Context): File =
        File(context.createDeviceProtectedStorageContext().filesDir, SNAPSHOT_FILE)

    private fun systemSnapshotFile(): File =
        File("/data/system/edgex/$SNAPSHOT_FILE")

    private fun makeHookReadable(file: File) {
        file.setReadable(true, false)
        file.setWritable(true, true)

        file.parentFile?.let { filesDir ->
            filesDir.setExecutable(true, false)
            filesDir.setReadable(true, false)
        }

        file.parentFile?.parentFile?.setExecutable(true, false)
    }
}
