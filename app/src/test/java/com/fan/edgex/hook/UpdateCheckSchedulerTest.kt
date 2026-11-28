package com.fan.edgex.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckSchedulerTest {

    @Test
    fun checkInterval_is48Hours() {
        assertEquals(48L * 60L * 60L * 1000L, UpdateCheckScheduler.CHECK_INTERVAL_MS)
    }

    @Test
    fun shouldTrigger_waitsForInitialBootDelayThenRespects48hInterval() {
        val bootDelay = UpdateCheckScheduler.INITIAL_DELAY_AFTER_BOOT_MS
        val interval = UpdateCheckScheduler.CHECK_INTERVAL_MS

        // Disabled or offline never triggers
        assertFalse(UpdateCheckScheduler.shouldTrigger(bootDelay + 1, 0L, enabled = false, hasNetwork = true))
        assertFalse(UpdateCheckScheduler.shouldTrigger(bootDelay + 1, 0L, enabled = true, hasNetwork = false))

        // Too soon after boot
        assertFalse(UpdateCheckScheduler.shouldTrigger(bootDelay - 1, 0L, enabled = true, hasNetwork = true))
        // Ready after boot delay
        assertTrue(UpdateCheckScheduler.shouldTrigger(bootDelay, 0L, enabled = true, hasNetwork = true))

        // Respects 48h cooldown after previous trigger
        val firstTrigger = bootDelay
        assertFalse(UpdateCheckScheduler.shouldTrigger(firstTrigger + interval - 1, firstTrigger, enabled = true, hasNetwork = true))
        assertTrue(UpdateCheckScheduler.shouldTrigger(firstTrigger + interval, firstTrigger, enabled = true, hasNetwork = true))
    }
}
