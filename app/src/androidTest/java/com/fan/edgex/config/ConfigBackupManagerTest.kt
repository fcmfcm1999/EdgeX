package com.fan.edgex.config

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ConfigBackupManagerTest {

    @Test
    fun exportAndImportRoundTripRestoresPrefsAndCustomIcons() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val originalBackup = ConfigBackupManager.buildBackup(context)
        val backupFile = File(context.cacheDir, "test-config-backup.json")
        val iconDir = File(context.filesDir, "multi_action_icons")
        val testIconName = "test_backup_icon.png"
        val testIconBytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val testActionId = "2026-12-06_testbackup"

        try {
            iconDir.mkdirs()
            File(iconDir, testIconName).writeBytes(testIconBytes)

            val prefs = context.configPrefs()
            prefs.edit()
                .putString(AppConfig.gestureAction("right_mid", "swipe_left"), "home")
                .putString(AppConfig.UI_ACCENT, "ocean")
                .putString(MultiActionStore.tempStepKey(), "temporary")
                .commit()
            MultiActionStore.save(
                prefs,
                MultiAction(
                    id = testActionId,
                    name = "Backup Test",
                    steps = mutableListOf(MultiActionStep("back", "Back", "back")),
                    iconRef = "${MultiActionIconCodec.PREFIX_CUSTOM}$testIconName",
                ),
            )

            val uri = Uri.fromFile(backupFile)
            val exportResult = ConfigBackupManager.exportToUri(context, uri)
            assertTrue(exportResult.isSuccess)
            assertTrue(backupFile.isFile && backupFile.length() > 0L)

            // Mutate prefs and delete the custom icon file before importing
            prefs.edit()
                .putString(AppConfig.gestureAction("right_mid", "swipe_left"), "recents")
                .putString(AppConfig.UI_ACCENT, "ember")
                .putString("extra_key_to_remove", "stale")
                .commit()
            File(iconDir, testIconName).delete()
            assertFalse(File(iconDir, testIconName).exists())

            val parsedResult = ConfigBackupManager.readBackupFromUri(context, uri)
            assertTrue(parsedResult.isSuccess)
            val backup = parsedResult.getOrThrow()
            assertFalse(backup.entries.containsKey(MultiActionStore.tempStepKey()))

            val applied = ConfigBackupManager.applyBackup(context, backup)
            assertTrue(applied)

            assertEquals("home", prefs.getString(AppConfig.gestureAction("right_mid", "swipe_left"), null))
            assertEquals("ocean", prefs.getString(AppConfig.UI_ACCENT, null))
            assertFalse(prefs.contains("extra_key_to_remove"))
            assertTrue(File(iconDir, testIconName).isFile)
            assertArrayEquals(testIconBytes, File(iconDir, testIconName).readBytes())
        } finally {
            backupFile.delete()
            ConfigBackupManager.applyBackup(context, originalBackup)
            File(iconDir, testIconName).delete()
        }
    }
}
