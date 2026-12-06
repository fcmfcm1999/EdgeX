package com.fan.edgex.config

import android.content.Context
import android.net.Uri
import com.fan.edgex.BuildConfig
import com.fan.edgex.service.UpdateCheckJobService
import com.fan.edgex.utils.LauncherIconController
import com.fan.edgex.utils.UpdateNotificationManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Base64

data class ConfigBackupSummary(
    val entryCount: Int,
    val customIconCount: Int,
)

class ConfigBackupException(val error: ConfigBackupError) : Exception(error.name)

object ConfigBackupManager {
    private const val CUSTOM_ICON_DIR = "multi_action_icons"
    private const val IO_BUFFER_SIZE = 8192

    fun buildBackup(context: Context, nowMillis: Long = System.currentTimeMillis()): ConfigBackupData {
        val prefs = context.configPrefs()
        val entries = ConfigBackupCodec.filterExportableEntries(prefs.all)
        val customIcons = collectCustomIcons(context, prefs)
        return ConfigBackupData(
            schemaVersion = ConfigBackupCodec.SCHEMA_VERSION,
            appVersion = BuildConfig.VERSION_NAME,
            exportedAt = ConfigBackupCodec.formatExportTimestamp(nowMillis),
            entries = entries,
            customIcons = customIcons,
        )
    }

    fun exportToUri(context: Context, uri: Uri): Result<ConfigBackupSummary> =
        runCatching {
            val backup = buildBackup(context)
            val payload = ConfigBackupCodec.encode(backup).toByteArray(Charsets.UTF_8)
            val outputStream = runCatching {
                context.contentResolver.openOutputStream(uri, "wt")
            }.getOrNull() ?: context.contentResolver.openOutputStream(uri)
                ?: throw IOException("Unable to open output stream for $uri")
            outputStream.use { out ->
                out.write(payload)
                out.flush()
            }
            ConfigBackupSummary(
                entryCount = backup.entries.size,
                customIconCount = backup.customIcons.size,
            )
        }

    fun readBackupFromUri(context: Context, uri: Uri): Result<ConfigBackupData> =
        runCatching {
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open input stream for $uri")
            val bytes = inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(IO_BUFFER_SIZE)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > ConfigBackupCodec.MAX_BACKUP_BYTES) {
                        throw ConfigBackupException(ConfigBackupError.FILE_TOO_LARGE)
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            val json = bytes.toString(Charsets.UTF_8)
            when (val parsed = ConfigBackupCodec.decode(json)) {
                is ConfigBackupParseResult.Success -> parsed.backup
                is ConfigBackupParseResult.Failure -> throw ConfigBackupException(parsed.error)
            }
        }

    fun applyBackup(context: Context, backup: ConfigBackupData): Boolean {
        val entries = ConfigBackupCodec.filterExportableEntries(backup.entries)
        val committed = context.configPrefs().edit().apply {
            clear()
            entries.forEach { (key, value) ->
                putString(key, value)
            }
        }.commit()
        if (!committed) return false

        restoreCustomIcons(context, backup.customIcons)
        context.syncRuntimeEnableFlagsFromConfiguredActions()
        context.broadcastFullConfigSnapshot()
        LauncherIconController.syncFromConfig(context)
        UpdateCheckJobService.syncSchedule(context)
        if (!context.getConfigBool(AppConfig.AUTO_UPDATE_CHECK, default = true)) {
            UpdateNotificationManager.cancel(context, null)
        }
        return true
    }

    private fun collectCustomIcons(
        context: Context,
        prefs: android.content.SharedPreferences,
    ): Map<String, String> {
        val iconDir = File(context.filesDir, CUSTOM_ICON_DIR)
        if (!iconDir.isDirectory) return emptyMap()

        val result = linkedMapOf<String, String>()
        val encoder = Base64.getEncoder()
        MultiActionStore.getAll(prefs)
            .mapNotNull { action -> MultiActionIconCodec.extractCustomFilename(action.iconRef) }
            .filter(ConfigBackupCodec::isSafeCustomIconFilename)
            .distinct()
            .sorted()
            .forEach { filename ->
                val file = File(iconDir, filename)
                if (file.isFile && file.canRead() && file.length() in 1L..ConfigBackupCodec.MAX_BACKUP_BYTES.toLong()) {
                    runCatching { file.readBytes() }
                        .getOrNull()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { bytes ->
                            result[filename] = encoder.encodeToString(bytes)
                        }
                }
            }
        return result
    }

    private fun restoreCustomIcons(context: Context, customIcons: Map<String, String>) {
        val iconDir = File(context.filesDir, CUSTOM_ICON_DIR)
        val validFilenames = customIcons.keys.filter(ConfigBackupCodec::isSafeCustomIconFilename).toSet()
        if (iconDir.isDirectory) {
            iconDir.listFiles()?.forEach { existing ->
                if (existing.isFile && existing.name !in validFilenames) {
                    existing.delete()
                }
            }
        }
        if (validFilenames.isEmpty()) return

        iconDir.mkdirs()
        customIcons.forEach { (filename, payload) ->
            if (filename !in validFilenames) return@forEach
            val bytes = ConfigBackupCodec.decodeBase64OrNull(payload) ?: return@forEach
            runCatching {
                File(iconDir, filename).writeBytes(bytes)
            }
        }
    }
}
