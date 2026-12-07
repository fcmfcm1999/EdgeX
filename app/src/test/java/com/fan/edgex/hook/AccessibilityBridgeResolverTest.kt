package com.fan.edgex.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityBridgeResolverTest {

    private class FakeBridge(
        @Suppress("unused") val mConnectionId: Int,
    )

    private class LegacyBridge(
        @Suppress("unused") val mId: Int,
    )

    private class FakeSystemActionPerformer(
        private val result: Boolean = true,
    ) {
        val performedActions = mutableListOf<Int>()

        @Suppress("unused")
        fun performSystemAction(action: Int): Boolean {
            performedActions.add(action)
            return result
        }
    }

    private class Android17Service(
        @Suppress("unused") var mCurrentUserId: Int = 0,
        private val bridgesByUser: Map<Int, FakeBridge>,
        @Suppress("unused") private val mSystemActionPerformer: FakeSystemActionPerformer? = null,
    ) {
        val requestedUsers = mutableListOf<Int>()

        @Suppress("unused")
        fun getInteractionBridge(userId: Int): FakeBridge {
            requestedUsers.add(userId)
            return bridgesByUser.getValue(userId)
        }

        @Suppress("unused")
        fun getSystemActionPerformer(): FakeSystemActionPerformer? = mSystemActionPerformer
    }

    private class Android16Service(
        private val bridge: FakeBridge,
    ) {
        @Suppress("unused")
        fun getInteractionBridge(): FakeBridge = bridge
    }

    private class LockedService(
        private val bridge: FakeBridge,
    ) {
        @Suppress("unused")
        private val mLock = Any()

        @Suppress("unused")
        private fun getInteractionBridgeLocked(): FakeBridge = bridge
    }

    private class LegacyQueryService(
        private val bridge: LegacyBridge,
    ) {
        @Suppress("unused")
        private val mLock = Any()

        @Suppress("unused")
        private fun getQueryBridge(): LegacyBridge = bridge
    }

    @Test
    fun resolveConnectionId_usesPerUserBridgeOnAndroid17() {
        val service = Android17Service(
            mCurrentUserId = 10,
            bridgesByUser = mapOf(
                0 to FakeBridge(101),
                10 to FakeBridge(202),
            ),
        )

        val connectionId = AccessibilityBridgeResolver.resolveConnectionId(service)

        assertEquals(202, connectionId)
        assertEquals(listOf(10), service.requestedUsers)
    }

    @Test
    fun resolveConnectionId_defaultsNegativeUserIdToSystemUser() {
        val service = Android17Service(
            mCurrentUserId = -10000,
            bridgesByUser = mapOf(0 to FakeBridge(77)),
        )

        val connectionId = AccessibilityBridgeResolver.resolveConnectionId(service)

        assertEquals(77, connectionId)
        assertEquals(listOf(0), service.requestedUsers)
    }

    @Test
    fun resolveConnectionId_usesZeroArgBridgeOnAndroid16() {
        val service = Android16Service(FakeBridge(42))

        assertEquals(42, AccessibilityBridgeResolver.resolveConnectionId(service))
    }

    @Test
    fun resolveConnectionId_supportsLockedAndLegacyBridges() {
        assertEquals(55, AccessibilityBridgeResolver.resolveConnectionId(LockedService(FakeBridge(55))))
        assertEquals(88, AccessibilityBridgeResolver.resolveConnectionId(LegacyQueryService(LegacyBridge(88))))
    }

    private class FieldOnlyPerformerService(
        @Suppress("unused") private val mSystemActionPerformer: FakeSystemActionPerformer,
    )

    @Test
    fun performSystemActionDirect_invokesSystemActionPerformer() {
        val performer = FakeSystemActionPerformer(result = true)
        val service = Android17Service(
            bridgesByUser = emptyMap(),
            mSystemActionPerformer = performer,
        )

        assertTrue(
            AccessibilityBridgeResolver.performSystemActionDirect(
                service,
                GlobalActionHelper.GLOBAL_ACTION_NOTIFICATIONS,
            )
        )
        assertEquals(listOf(GlobalActionHelper.GLOBAL_ACTION_NOTIFICATIONS), performer.performedActions)
    }

    @Test
    fun resolveSystemActionPerformerHandle_reusesHandleAndSupportsFieldFallback() {
        val performer = FakeSystemActionPerformer(result = true)
        val service = FieldOnlyPerformerService(performer)

        val handle = AccessibilityBridgeResolver.resolveSystemActionPerformerHandle(service)

        assertTrue(handle != null)
        assertTrue(handle!!.perform(GlobalActionHelper.GLOBAL_ACTION_BACK))
        assertTrue(handle.perform(GlobalActionHelper.GLOBAL_ACTION_HOME))
        assertEquals(
            listOf(GlobalActionHelper.GLOBAL_ACTION_BACK, GlobalActionHelper.GLOBAL_ACTION_HOME),
            performer.performedActions,
        )
    }

    @Test
    fun performSystemActionDirect_returnsFalseWhenUnavailable() {
        val service = Android16Service(FakeBridge(1))

        assertFalse(
            AccessibilityBridgeResolver.performSystemActionDirect(
                service,
                GlobalActionHelper.GLOBAL_ACTION_HOME,
            )
        )
    }
}
