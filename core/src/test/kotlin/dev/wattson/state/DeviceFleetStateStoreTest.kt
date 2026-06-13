package dev.wattson.state

import dev.wattson.handler.Reading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceFleetStateStoreTest {
    private val store = DeviceFleetStateStore()

    private fun discoverBoth() {
        store.onDiscovered(serial = "P351TEST", deviceId = "delta-3-plus", displayName = "Delta 3 Plus")
        store.onDiscovered(serial = "DC01TEST", deviceId = "alternator-charger", displayName = "Alternator Charger")
    }

    @Test
    fun discoveryCreatesADeviceInTheDiscoveredPhase() {
        discoverBoth()

        val device = store.devices.value.getValue("P351TEST")

        assertEquals(ConnectionPhase.DISCOVERED, device.phase)
        assertEquals("Delta 3 Plus", device.displayName)
    }

    @Test
    fun phaseUpdatesKeepTheReadings() {
        discoverBoth()
        store.onReadings("P351TEST", listOf(Reading("battery_soc", "Battery", "%", 98.6)))

        store.onPhase("P351TEST", ConnectionPhase.RECONNECTING, "disconnected (status 8)")

        val device = store.devices.value.getValue("P351TEST")
        assertEquals(ConnectionPhase.RECONNECTING, device.phase)
        assertEquals("disconnected (status 8)", device.statusMessage)
        assertEquals(98.6, device.readings.getValue("battery_soc").value, 0.01)
    }

    @Test
    fun readingsMergeLatestPerKey() {
        discoverBoth()
        store.onReadings("P351TEST", listOf(Reading("battery_soc", "Battery", "%", 98.6)))

        store.onReadings(
            "P351TEST",
            listOf(Reading("battery_soc", "Battery", "%", 98.4), Reading("input_power", "Input", "W", 120.0)),
        )

        val readings = store.devices.value.getValue("P351TEST").readings
        assertEquals(98.4, readings.getValue("battery_soc").value, 0.01)
        assertEquals(120.0, readings.getValue("input_power").value, 0.01)
    }

    @Test
    fun eventsForUnknownSerialsAreIgnored() {
        store.onPhase("GHOST", ConnectionPhase.AUTHENTICATED)
        store.onReadings("GHOST", listOf(Reading("battery_soc", "Battery", "%", 1.0)))

        assertTrue(store.devices.value.isEmpty())
    }

    @Test
    fun flattenNamespacesByDeviceIdAndAppliesDerivedReadings() {
        discoverBoth()
        store.onReadings(
            "P351TEST",
            listOf(Reading("input_power", "Input", "W", 250.0), Reading("output_power", "Output", "W", 80.0)),
        )
        store.onReadings("DC01TEST", listOf(Reading("dc_power", "DC power", "W", 0.0)))

        val flattened = DeviceFleetStateStore.flattenReadings(store.devices.value)

        assertEquals(250.0, flattened.getValue("delta-3-plus:input_power").value, 0.01)
        assertEquals(0.0, flattened.getValue("alternator-charger:dc_power").value, 0.01)
        assertEquals(170.0, flattened.getValue("derived:net_power").value, 0.01)
        assertNull(flattened["battery_soc"]) // never un-namespaced
    }
}
