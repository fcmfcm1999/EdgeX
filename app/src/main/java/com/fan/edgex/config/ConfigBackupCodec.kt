package com.fan.edgex.config

import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Base64
import java.util.Date
import java.util.Locale

data class ConfigBackupData(
    val schemaVersion: Int = ConfigBackupCodec.SCHEMA_VERSION,
    val appVersion: String = "",
    val exportedAt: String = "",
    val entries: Map<String, String>,
    val customIcons: Map<String, String> = emptyMap(),
)

enum class ConfigBackupError {
    EMPTY_INPUT,
    FILE_TOO_LARGE,
    INVALID_JSON,
    INVALID_FORMAT,
    UNSUPPORTED_VERSION,
    INVALID_ENTRIES,
}

sealed class ConfigBackupParseResult {
    data class Success(val backup: ConfigBackupData) : ConfigBackupParseResult()
    data class Failure(val error: ConfigBackupError) : ConfigBackupParseResult()
}

object ConfigBackupCodec {
    const val FORMAT_ID = "edgex-config"
    const val SCHEMA_VERSION = 1
    const val MAX_BACKUP_BYTES = 8 * 1024 * 1024
    const val MIME_TYPE_JSON = "application/json"

    private const val KEY_FORMAT = "format"
    private const val KEY_SCHEMA_VERSION = "schemaVersion"
    private const val KEY_APP_VERSION = "appVersion"
    private const val KEY_EXPORTED_AT = "exportedAt"
    private const val KEY_ENTRIES = "entries"
    private const val KEY_CUSTOM_ICONS = "customIcons"

    fun defaultBackupFileName(nowMillis: Long = System.currentTimeMillis()): String {
        val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(nowMillis))
        return "edgex-config-$timestamp.json"
    }

    fun formatExportTimestamp(nowMillis: Long = System.currentTimeMillis()): String =
        Instant.ofEpochMilli(nowMillis).toString()

    fun filterExportableEntries(rawEntries: Map<String, *>): Map<String, String> {
        val result = linkedMapOf<String, String>()
        rawEntries.entries
            .asSequence()
            .filter { (key, value) -> isExportableKey(key) && value != null }
            .sortedBy { it.key }
            .forEach { (key, value) ->
                result[key] = value.toString()
            }
        return result
    }

    fun isExportableKey(key: String): Boolean =
        key.isNotBlank() && key != MultiActionStore.tempStepKey()

    fun isSafeCustomIconFilename(filename: String): Boolean {
        if (filename.isBlank() || filename.length > 128) return false
        if (filename == "." || filename == "..") return false
        if (filename.contains('/') || filename.contains('\\')) return false
        return filename.none { it.code < 0x20 }
    }

    fun encode(backup: ConfigBackupData): String {
        val sortedEntries = filterExportableEntries(backup.entries)
        val sortedIcons = linkedMapOf<String, String>()
        backup.customIcons.entries
            .asSequence()
            .filter { (filename, payload) -> isSafeCustomIconFilename(filename) && payload.isNotBlank() }
            .sortedBy { it.key }
            .forEach { (filename, payload) ->
                sortedIcons[filename] = payload
            }

        return buildString {
            append("{\n")
            append("  ").append(quoteString(KEY_FORMAT)).append(": ").append(quoteString(FORMAT_ID)).append(",\n")
            append("  ").append(quoteString(KEY_SCHEMA_VERSION)).append(": ").append(backup.schemaVersion).append(",\n")
            append("  ").append(quoteString(KEY_APP_VERSION)).append(": ").append(quoteString(backup.appVersion)).append(",\n")
            append("  ").append(quoteString(KEY_EXPORTED_AT)).append(": ").append(quoteString(backup.exportedAt)).append(",\n")
            append("  ").append(quoteString(KEY_ENTRIES)).append(": ")
            appendStringMap(sortedEntries, indent = "  ")
            if (sortedIcons.isNotEmpty()) {
                append(",\n")
                append("  ").append(quoteString(KEY_CUSTOM_ICONS)).append(": ")
                appendStringMap(sortedIcons, indent = "  ")
            }
            append("\n}")
        }
    }

    fun decode(json: String): ConfigBackupParseResult {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) {
            return ConfigBackupParseResult.Failure(ConfigBackupError.EMPTY_INPUT)
        }

        val parsed = JsonParser(trimmed).parse()
            ?: return ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_JSON)
        val root = parsed as? Map<*, *>
            ?: return ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_FORMAT)

        val format = root[KEY_FORMAT] as? String
        if (format != FORMAT_ID) {
            return ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_FORMAT)
        }

        val schemaVersion = parseSchemaVersion(root[KEY_SCHEMA_VERSION])
            ?: return ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_FORMAT)
        if (schemaVersion <= 0) {
            return ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_FORMAT)
        }
        if (schemaVersion > SCHEMA_VERSION) {
            return ConfigBackupParseResult.Failure(ConfigBackupError.UNSUPPORTED_VERSION)
        }

        val rawEntries = root[KEY_ENTRIES] as? Map<*, *>
            ?: return ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_ENTRIES)
        val entries = linkedMapOf<String, String>()
        for ((rawKey, rawValue) in rawEntries) {
            val key = rawKey as? String ?: return ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_ENTRIES)
            if (!isExportableKey(key)) continue
            val value = when (rawValue) {
                is String -> rawValue
                is Boolean -> rawValue.toString()
                is Number -> formatJsonNumber(rawValue)
                else -> return ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_ENTRIES)
            }
            entries[key] = value
        }

        val customIcons = linkedMapOf<String, String>()
        val rawCustomIcons = root[KEY_CUSTOM_ICONS]
        if (rawCustomIcons != null) {
            val iconMap = rawCustomIcons as? Map<*, *>
                ?: return ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_FORMAT)
            for ((rawFilename, rawPayload) in iconMap) {
                val filename = rawFilename as? String ?: continue
                val payload = rawPayload as? String ?: continue
                if (!isSafeCustomIconFilename(filename) || payload.isBlank()) continue
                if (decodeBase64OrNull(payload) != null) {
                    customIcons[filename] = payload
                }
            }
        }

        return ConfigBackupParseResult.Success(
            ConfigBackupData(
                schemaVersion = schemaVersion,
                appVersion = root[KEY_APP_VERSION] as? String ?: "",
                exportedAt = root[KEY_EXPORTED_AT] as? String ?: "",
                entries = entries,
                customIcons = customIcons,
            ),
        )
    }

    internal fun decodeBase64OrNull(encoded: String): ByteArray? =
        runCatching {
            Base64.getDecoder().decode(encoded)
        }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun parseSchemaVersion(value: Any?): Int? =
        when (value) {
            is Long -> value.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
            is Int -> value
            is Double -> value.takeIf { it % 1.0 == 0.0 && it in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble() }?.toInt()
            else -> null
        }

    private fun formatJsonNumber(value: Number): String =
        when (value) {
            is Long, is Int -> value.toString()
            else -> value.toString()
        }

    private fun StringBuilder.appendStringMap(map: Map<String, String>, indent: String) {
        if (map.isEmpty()) {
            append("{}")
            return
        }
        append("{\n")
        val childIndent = "$indent  "
        val iterator = map.entries.iterator()
        while (iterator.hasNext()) {
            val (key, value) = iterator.next()
            append(childIndent)
                .append(quoteString(key))
                .append(": ")
                .append(quoteString(value))
            if (iterator.hasNext()) {
                append(",")
            }
            append("\n")
        }
        append(indent).append("}")
    }

    private fun quoteString(value: String): String = buildString(value.length + 2) {
        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) {
                    append("\\u%04x".format(Locale.US, char.code))
                } else {
                    append(char)
                }
            }
        }
        append('"')
    }

    private class JsonParser(private val source: String) {
        private var index = 0

        fun parse(): Any? {
            skipWhitespace()
            val value = parseValue() ?: return null
            skipWhitespace()
            return if (index == source.length) value else null
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            if (index >= source.length) return null
            return when (source[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", JsonNull)
                '-', in '0'..'9' -> parseNumber()
                else -> null
            }
        }

        private fun parseObject(): Map<String, Any?>? {
            if (source[index++] != '{') return null
            skipWhitespace()
            val result = linkedMapOf<String, Any?>()
            if (index < source.length && source[index] == '}') {
                index++
                return result
            }
            while (index < source.length) {
                skipWhitespace()
                val key = parseString() ?: return null
                skipWhitespace()
                if (index >= source.length || source[index++] != ':') return null
                val rawValue = parseValue() ?: return null
                result[key] = if (rawValue === JsonNull) null else rawValue
                skipWhitespace()
                when {
                    index >= source.length -> return null
                    source[index] == ',' -> index++
                    source[index] == '}' -> {
                        index++
                        return result
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun parseArray(): List<Any?>? {
            if (source[index++] != '[') return null
            skipWhitespace()
            val result = mutableListOf<Any?>()
            if (index < source.length && source[index] == ']') {
                index++
                return result
            }
            while (index < source.length) {
                val rawValue = parseValue() ?: return null
                result.add(if (rawValue === JsonNull) null else rawValue)
                skipWhitespace()
                when {
                    index >= source.length -> return null
                    source[index] == ',' -> index++
                    source[index] == ']' -> {
                        index++
                        return result
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun parseString(): String? {
            if (index >= source.length || source[index] != '"') return null
            index++
            val result = StringBuilder()
            while (index < source.length) {
                val char = source[index++]
                when (char) {
                    '"' -> return result.toString()
                    '\\' -> {
                        if (index >= source.length) return null
                        when (val escaped = source[index++]) {
                            '"', '\\', '/' -> result.append(escaped)
                            'b' -> result.append('\b')
                            'f' -> result.append('\u000C')
                            'n' -> result.append('\n')
                            'r' -> result.append('\r')
                            't' -> result.append('\t')
                            'u' -> {
                                if (index + 4 > source.length) return null
                                val codePoint = source.substring(index, index + 4).toIntOrNull(16) ?: return null
                                result.append(codePoint.toChar())
                                index += 4
                            }
                            else -> return null
                        }
                    }
                    else -> if (char.code < 0x20) return null else result.append(char)
                }
            }
            return null
        }

        private fun parseLiteral(literal: String, value: Any): Any? {
            if (!source.startsWith(literal, index)) return null
            index += literal.length
            return value
        }

        private fun parseNumber(): Number? {
            val start = index
            if (source[index] == '-') index++
            if (index >= source.length) return null
            if (source[index] == '0') {
                index++
            } else if (source[index] in '1'..'9') {
                while (index < source.length && source[index] in '0'..'9') index++
            } else {
                return null
            }
            var isFloating = false
            if (index < source.length && source[index] == '.') {
                isFloating = true
                index++
                if (index >= source.length || source[index] !in '0'..'9') return null
                while (index < source.length && source[index] in '0'..'9') index++
            }
            if (index < source.length && (source[index] == 'e' || source[index] == 'E')) {
                isFloating = true
                index++
                if (index < source.length && (source[index] == '+' || source[index] == '-')) index++
                if (index >= source.length || source[index] !in '0'..'9') return null
                while (index < source.length && source[index] in '0'..'9') index++
            }
            val token = source.substring(start, index)
            return if (isFloating) token.toDoubleOrNull() else token.toLongOrNull() ?: token.toDoubleOrNull()
        }

        private fun skipWhitespace() {
            while (index < source.length && source[index].isWhitespace()) index++
        }

        private object JsonNull
    }
}
