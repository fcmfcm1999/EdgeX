package com.fan.edgex.config

object MultiActionIconCodec {
    const val PREFIX_APP = "app:"
    const val PREFIX_CUSTOM = "custom:"
    private const val PAYLOAD_SEPARATOR = '|'

    fun extractAppPackage(iconRef: String): String? =
        iconRef.takeIf { it.startsWith(PREFIX_APP) }
            ?.removePrefix(PREFIX_APP)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    fun extractCustomFilename(iconRef: String): String? =
        iconRef.takeIf { it.startsWith(PREFIX_CUSTOM) }
            ?.removePrefix(PREFIX_CUSTOM)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    fun encodePayload(filename: String, base64Data: String): String =
        "$filename$PAYLOAD_SEPARATOR$base64Data"

    fun matchesFilename(payload: String?, filename: String): Boolean {
        if (payload.isNullOrBlank() || filename.isBlank()) return false
        val sep = payload.indexOf(PAYLOAD_SEPARATOR)
        if (sep <= 0 || sep >= payload.lastIndex) return false
        return payload.substring(0, sep) == filename
    }

    fun extractBase64(iconRef: String, payload: String?): String? {
        val expectedFilename = extractCustomFilename(iconRef) ?: return null
        if (payload.isNullOrBlank()) return null
        val sep = payload.indexOf(PAYLOAD_SEPARATOR)
        if (sep <= 0 || sep >= payload.lastIndex) return null
        val storedFilename = payload.substring(0, sep)
        if (storedFilename != expectedFilename) return null
        return payload.substring(sep + 1).takeIf { it.isNotBlank() }
    }
}
