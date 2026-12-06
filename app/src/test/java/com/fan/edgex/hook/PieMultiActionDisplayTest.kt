package com.fan.edgex.hook

import android.os.Handler
import com.fan.edgex.config.AppConfig
import com.fan.edgex.config.MultiActionStore
import org.junit.Assert.assertEquals
import org.junit.Test

class PieMultiActionDisplayTest {

    private fun createDispatcher(config: Map<String, String>): GestureActionDispatcher =
        GestureActionDispatcher(
            resolveConfig = { key -> config[key].orEmpty() },
            handlerProvider = { error("Handler should not be needed for label resolution") },
            log = {},
        )

    @Test
    fun resolvePieSlotLabelUsesMultiActionNameWhenSlotLabelNotSynced() {
        val id = "2026-12-06_132000"
        val dispatcher = createDispatcher(
            mapOf(
                AppConfig.pieSlot("right", 1, 0) to MultiActionStore.actionCode(id),
                MultiActionStore.nameKey(id) to "一键清理",
            ),
        )

        val label = dispatcher.resolvePieSlotLabel("right", 1, 0, MultiActionStore.actionCode(id))
        assertEquals("一键清理", label)
    }

    @Test
    fun resolvePieSlotLabelPrefersLiveMultiActionNameOverStaleSlotLabel() {
        val id = "2026-12-06_132000"
        val dispatcher = createDispatcher(
            mapOf(
                AppConfig.pieSlot("left", 2, 1) to MultiActionStore.actionCode(id),
                AppConfig.pieSlotLabel("left", 2, 1) to "旧名称",
                MultiActionStore.nameKey(id) to "新名称",
            ),
        )

        val label = dispatcher.resolvePieSlotLabel("left", 2, 1, MultiActionStore.actionCode(id))
        assertEquals("新名称", label)
    }

    @Test
    fun resolvePieSlotLabelFallsBackToMultiWhenNameMissing() {
        val id = "deleted_action"
        val dispatcher = createDispatcher(emptyMap())

        val label = dispatcher.resolvePieSlotLabel("right", 1, 0, MultiActionStore.actionCode(id))
        assertEquals("Multi", label)
    }
}
