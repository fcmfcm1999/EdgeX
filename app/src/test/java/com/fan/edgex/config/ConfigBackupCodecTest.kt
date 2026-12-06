package com.fan.edgex.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ConfigBackupCodecTest {

    @Test
    fun encodeAndDecodeRoundTripPreservesEntriesSpecialCharsAndCustomIcons() {
        val iconBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val iconBase64 = Base64.getEncoder().encodeToString(iconBytes)
        val stepsJson = """[{"code":"back","label":"返回 \"测试\"","iconCode":"back"}]"""
        val backup = ConfigBackupData(
            schemaVersion = ConfigBackupCodec.SCHEMA_VERSION,
            appVersion = "2.1.3",
            exportedAt = "2026-12-06T07:35:00Z",
            entries = mapOf(
                AppConfig.GESTURES_ENABLED to "true",
                AppConfig.gestureAction("right_mid", "swipe_left") to "back",
                AppConfig.gestureActionLabel("right_mid", "swipe_left") to "返回\n上一页\t\\test",
                MultiActionStore.stepsKey("2026-12-06_120000") to stepsJson,
                MultiActionStore.tempStepKey() to "should_be_filtered",
            ),
            customIcons = mapOf(
                "custom-1.png" to iconBase64,
                "../escape.png" to iconBase64,
            ),
        )

        val encoded = ConfigBackupCodec.encode(backup)
        val decoded = ConfigBackupCodec.decode(encoded)

        assertTrue(decoded is ConfigBackupParseResult.Success)
        val result = (decoded as ConfigBackupParseResult.Success).backup
        assertEquals(ConfigBackupCodec.SCHEMA_VERSION, result.schemaVersion)
        assertEquals("2.1.3", result.appVersion)
        assertEquals("2026-12-06T07:35:00Z", result.exportedAt)
        assertEquals(
            mapOf(
                AppConfig.GESTURES_ENABLED to "true",
                AppConfig.gestureAction("right_mid", "swipe_left") to "back",
                AppConfig.gestureActionLabel("right_mid", "swipe_left") to "返回\n上一页\t\\test",
                MultiActionStore.stepsKey("2026-12-06_120000") to stepsJson,
            ),
            result.entries,
        )
        assertEquals(mapOf("custom-1.png" to iconBase64), result.customIcons)
    }

    @Test
    fun filterExportableEntriesExcludesTempBlankAndNullValuesAndSortsKeys() {
        val filtered = ConfigBackupCodec.filterExportableEntries(
            mapOf(
                "z_key" to 42,
                "a_key" to true,
                "" to "blank",
                "   " to "whitespace",
                MultiActionStore.tempStepKey() to "temp",
                "null_key" to null,
            ),
        )

        assertEquals(listOf("a_key", "z_key"), filtered.keys.toList())
        assertEquals("true", filtered["a_key"])
        assertEquals("42", filtered["z_key"])
    }

    @Test
    fun decodeRejectsInvalidInputsWithExpectedErrors() {
        assertEquals(
            ConfigBackupParseResult.Failure(ConfigBackupError.EMPTY_INPUT),
            ConfigBackupCodec.decode("   "),
        )
        assertEquals(
            ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_JSON),
            ConfigBackupCodec.decode("{not-json"),
        )
        assertEquals(
            ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_FORMAT),
            ConfigBackupCodec.decode("[]"),
        )
        assertEquals(
            ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_FORMAT),
            ConfigBackupCodec.decode("""{"format":"other","schemaVersion":1,"entries":{}}"""),
        )
        assertEquals(
            ConfigBackupParseResult.Failure(ConfigBackupError.UNSUPPORTED_VERSION),
            ConfigBackupCodec.decode("""{"format":"edgex-config","schemaVersion":99,"entries":{}}"""),
        )
        assertEquals(
            ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_FORMAT),
            ConfigBackupCodec.decode("""{"format":"edgex-config","schemaVersion":0,"entries":{}}"""),
        )
        assertEquals(
            ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_ENTRIES),
            ConfigBackupCodec.decode("""{"format":"edgex-config","schemaVersion":1}"""),
        )
        assertEquals(
            ConfigBackupParseResult.Failure(ConfigBackupError.INVALID_ENTRIES),
            ConfigBackupCodec.decode("""{"format":"edgex-config","schemaVersion":1,"entries":{"k":{"nested":true}}}"""),
        )
    }

    @Test
    fun decodeIgnoresUnknownMetadataAndNormalizesPrimitiveEntryValues() {
        val raw = """
            {
              "format": "edgex-config",
              "schemaVersion": 1,
              "extraFutureField": [1, 2, {"a": null}],
              "entries": {
                "gestures_enabled": true,
                "pie_size_scale": 1.25,
                "fluid_effect_size": 63,
                "_edit_step_tmp": "ignored"
              },
              "customIcons": {
                "bad/path.png": "AQID",
                "bad-base64.png": "!!!not-base64!!!",
                "good.png": "AQID"
              }
            }
        """.trimIndent()

        val decoded = ConfigBackupCodec.decode(raw)
        assertTrue(decoded is ConfigBackupParseResult.Success)
        val backup = (decoded as ConfigBackupParseResult.Success).backup
        assertEquals(
            mapOf(
                "gestures_enabled" to "true",
                "pie_size_scale" to "1.25",
                "fluid_effect_size" to "63",
            ),
            backup.entries,
        )
        assertEquals(mapOf("good.png" to "AQID"), backup.customIcons)
    }

    @Test
    fun safeCustomIconFilenameRejectsPathTraversal() {
        assertTrue(ConfigBackupCodec.isSafeCustomIconFilename("abc-123.png"))
        assertFalse(ConfigBackupCodec.isSafeCustomIconFilename(""))
        assertFalse(ConfigBackupCodec.isSafeCustomIconFilename("."))
        assertFalse(ConfigBackupCodec.isSafeCustomIconFilename(".."))
        assertFalse(ConfigBackupCodec.isSafeCustomIconFilename("../a.png"))
        assertFalse(ConfigBackupCodec.isSafeCustomIconFilename("dir/a.png"))
        assertFalse(ConfigBackupCodec.isSafeCustomIconFilename("dir\\a.png"))
    }

    @Test
    fun defaultBackupFileNameMatchesExpectedPattern() {
        val name = ConfigBackupCodec.defaultBackupFileName(1_700_000_000_000L)
        assertTrue(name.matches(Regex("""edgex-config-\d{8}-\d{6}\.json""")))
    }
}
