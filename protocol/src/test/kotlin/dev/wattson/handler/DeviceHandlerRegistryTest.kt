package dev.wattson.handler

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeviceHandlerRegistryTest {
    @Test
    fun resolvesTheDelta3PlusBySerialPrefix() {
        val handler = DeviceHandlerRegistry.handlerFor("P351ZEB4ZEAL0001")

        assertEquals("delta-3-plus", handler?.deviceId)
        assertEquals("Delta 3 Plus", handler?.displayName)
    }

    @Test
    fun returnsNullForAnUnknownSerial() {
        assertNull(DeviceHandlerRegistry.handlerFor("X999UNKNOWN00001"))
    }
}
