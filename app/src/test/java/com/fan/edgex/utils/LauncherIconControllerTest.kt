package com.fan.edgex.utils

import android.content.pm.PackageManager
import com.fan.edgex.config.AppConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconControllerTest {

    @Test
    fun launcherAliasClassNameMatchesManifestDeclaration() {
        assertEquals("com.fan.edgex.ui.LauncherAlias", LauncherIconController.LAUNCHER_ALIAS_CLASS_NAME)
        assertEquals("hide_launcher_icon", AppConfig.HIDE_LAUNCHER_ICON)
    }

    @Test
    fun targetComponentStateMapsHiddenFlagCorrectly() {
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            LauncherIconController.targetComponentState(hidden = true),
        )
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            LauncherIconController.targetComponentState(hidden = false),
        )
    }

    @Test
    fun isComponentHiddenOnlyTrueWhenDisabled() {
        assertTrue(LauncherIconController.isComponentHidden(PackageManager.COMPONENT_ENABLED_STATE_DISABLED))
        assertFalse(LauncherIconController.isComponentHidden(PackageManager.COMPONENT_ENABLED_STATE_ENABLED))
        assertFalse(LauncherIconController.isComponentHidden(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT))
    }
}
