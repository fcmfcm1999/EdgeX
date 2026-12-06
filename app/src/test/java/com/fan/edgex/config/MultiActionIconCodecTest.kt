package com.fan.edgex.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiActionIconCodecTest {

    @Test
    fun extractAppPackageParsesValidPrefix() {
        assertEquals("com.example.app", MultiActionIconCodec.extractAppPackage("app:com.example.app"))
        assertEquals("com.example.app", MultiActionIconCodec.extractAppPackage("app: com.example.app "))
        assertNull(MultiActionIconCodec.extractAppPackage("app:"))
        assertNull(MultiActionIconCodec.extractAppPackage("custom:icon.png"))
        assertNull(MultiActionIconCodec.extractAppPackage(""))
    }

    @Test
    fun extractCustomFilenameParsesValidPrefix() {
        assertEquals("abc.png", MultiActionIconCodec.extractCustomFilename("custom:abc.png"))
        assertNull(MultiActionIconCodec.extractCustomFilename("custom:"))
        assertNull(MultiActionIconCodec.extractCustomFilename("app:com.example.app"))
    }

    @Test
    fun encodeAndExtractBase64RoundTripsForMatchingFilename() {
        val payload = MultiActionIconCodec.encodePayload("icon-1.png", "UklGRg==")
        assertTrue(MultiActionIconCodec.matchesFilename(payload, "icon-1.png"))
        assertFalse(MultiActionIconCodec.matchesFilename(payload, "icon-2.png"))
        assertEquals("UklGRg==", MultiActionIconCodec.extractBase64("custom:icon-1.png", payload))
    }

    @Test
    fun extractBase64RejectsMismatchedOrMalformedPayload() {
        val payload = MultiActionIconCodec.encodePayload("old.png", "UklGRg==")
        assertNull(MultiActionIconCodec.extractBase64("custom:new.png", payload))
        assertNull(MultiActionIconCodec.extractBase64("custom:old.png", ""))
        assertNull(MultiActionIconCodec.extractBase64("custom:old.png", "old.png|"))
        assertNull(MultiActionIconCodec.extractBase64("custom:old.png", "|UklGRg=="))
        assertNull(MultiActionIconCodec.extractBase64("app:com.example.app", payload))
    }

    @Test
    fun multiActionRuntimeKeysAreIncludedInHookSnapshot() {
        val id = "2026-12-06_132000"
        assertEquals(id, MultiActionStore.extractId("multi_action:$id"))
        assertNull(MultiActionStore.extractId("multi_action:"))
        assertNull(MultiActionStore.extractId("launch_app:com.example"))

        assertTrue(HookConfigSnapshot.isHookRuntimeKey(MultiActionStore.nameKey(id)))
        assertTrue(HookConfigSnapshot.isHookRuntimeKey(MultiActionStore.iconKey(id)))
        assertTrue(HookConfigSnapshot.isHookRuntimeKey(MultiActionStore.iconDataKey(id)))
    }
}
