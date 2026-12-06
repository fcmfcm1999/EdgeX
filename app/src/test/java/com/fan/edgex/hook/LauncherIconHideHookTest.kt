package com.fan.edgex.hook

import com.fan.edgex.BuildConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconHideHookTest {

    @Test
    fun suppressesSyntheticActivityOnlyForEdgeXPackage() {
        assertTrue(LauncherIconHideHook.shouldSuppressSyntheticActivity(BuildConfig.APPLICATION_ID))
        assertFalse(LauncherIconHideHook.shouldSuppressSyntheticActivity("com.android.settings"))
        assertFalse(LauncherIconHideHook.shouldSuppressSyntheticActivity(null))
        assertFalse(LauncherIconHideHook.shouldSuppressSyntheticActivity(""))
    }
}
