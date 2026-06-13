package dev.wattson.dashboard

import dev.wattson.handler.Reading
import dev.wattson.state.ConnectionPhase
import dev.wattson.state.DeviceState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CarDashboardTest {
    private fun reading(key: String, value: Double) = Reading(key, key, "", value)

    private fun delta(
        phase: ConnectionPhase = ConnectionPhase.AUTHENTICATED,
        lastReadingAt: Long? = 1_000L,
        readings: List<Reading> = listOf(
            reading("battery_soc", 98.0),
            reading("input_power", 300.0),
            reading("output_power", 55.0),
            reading("charge_remaining_minutes", 200.0),
            reading("discharge_remaining_minutes", 760.0),
        ),
    ) = DeviceState("AA:BB:CC:00:00:01", "delta-3-plus", "Delta 3 Plus", phase, null, readings.associateBy { reading -> reading.key }, lastReadingAt)

    private fun alternator(
        phase: ConnectionPhase = ConnectionPhase.AUTHENTICATED,
        lastReadingAt: Long? = 1_000L,
        mode: Double = 1.0,
    ) = DeviceState(
        "AA:BB:CC:00:00:02", "alternator-charger", "Alternator Charger", phase, null,
        listOf(reading("charger_mode", mode), reading("car_battery_voltage", 12.57)).associateBy { reading -> reading.key },
        lastReadingAt,
    )

    private fun cell(cells: List<CarCell>, slot: CarCellSlot) = cells.first { carCell -> carCell.slot == slot }

    @Test
    fun `connected charging fleet renders all five cells`() {
        val devices = mapOf("AA:BB:CC:00:00:01" to delta(), "AA:BB:CC:00:00:02" to alternator(mode = 1.0))
        val cells = CarDashboard.build(devices, nowMillis = 1_500L)

        assertEquals(5, cells.size)
        with(cell(cells, CarCellSlot.BATTERY)) { assertEquals("98 %", primary); assertEquals("Delta 3 Plus", secondary); assertFalse(isStale) }
        with(cell(cells, CarCellSlot.ALTERNATOR_STATE)) { assertEquals("Charging", primary); assertEquals("Alternator", secondary); assertEquals(CarCellTint.CHARGING, tint) }
        with(cell(cells, CarCellSlot.NET_FLOW)) { assertEquals("+245 W", primary); assertEquals(CarCellTint.POSITIVE, tint) }
        with(cell(cells, CarCellSlot.TIME_REMAINING)) { assertEquals("3 h 20 min", primary); assertEquals("To full", secondary) }
        with(cell(cells, CarCellSlot.CAR_BATTERY)) { assertEquals("12.6 V", primary); assertEquals("Car battery", secondary) }
    }

    @Test
    fun `draining flips the time cell to time-to-empty and tints net flow negative`() {
        val drainingDelta = delta(readings = listOf(
            reading("battery_soc", 87.0),
            reading("input_power", 0.0),
            reading("output_power", 65.0),
            reading("charge_remaining_minutes", 200.0),
            reading("discharge_remaining_minutes", 760.0),
        ))
        val cells = CarDashboard.build(mapOf("AA:BB:CC:00:00:01" to drainingDelta), nowMillis = 1_500L)
        with(cell(cells, CarCellSlot.NET_FLOW)) { assertEquals("-65 W", primary); assertEquals(CarCellTint.NEGATIVE, tint) }
        with(cell(cells, CarCellSlot.TIME_REMAINING)) { assertEquals("12 h 40 min", primary); assertEquals("To empty", secondary) }
    }

    @Test
    fun `missing alternator shows placeholders for its two cells only`() {
        val cells = CarDashboard.build(mapOf("AA:BB:CC:00:00:01" to delta()), nowMillis = 1_500L)
        with(cell(cells, CarCellSlot.ALTERNATOR_STATE)) { assertTrue(isPlaceholder); assertEquals("-", primary); assertEquals("Finding alternator", secondary) }
        with(cell(cells, CarCellSlot.CAR_BATTERY)) { assertTrue(isPlaceholder); assertEquals("- V", primary); assertEquals("Finding alternator", secondary) }
        assertFalse(cell(cells, CarCellSlot.BATTERY).isPlaceholder)
    }

    @Test
    fun `a reading older than the threshold marks its cells stale but keeps the last value`() {
        val devices = mapOf("AA:BB:CC:00:00:01" to delta(lastReadingAt = 1_000L), "AA:BB:CC:00:00:02" to alternator(lastReadingAt = 1_000L))
        val cells = CarDashboard.build(devices, nowMillis = 1_000L + Staleness.STALE_THRESHOLD_MILLIS + 1)
        assertTrue(cell(cells, CarCellSlot.BATTERY).isStale)
        assertEquals("98 %", cell(cells, CarCellSlot.BATTERY).primary)
        assertTrue(cell(cells, CarCellSlot.ALTERNATOR_STATE).isStale)
    }

    @Test
    fun `reconnecting device with prior data shows its last value as stale, not a placeholder`() {
        val devices = mapOf("AA:BB:CC:00:00:01" to delta(phase = ConnectionPhase.RECONNECTING, lastReadingAt = 1_000L))
        val cells = CarDashboard.build(devices, nowMillis = 1_200L)
        with(cell(cells, CarCellSlot.BATTERY)) { assertFalse(isPlaceholder); assertTrue(isStale); assertEquals("98 %", primary) }
    }

    @Test
    fun `idle alternator is not tinted as active`() {
        val devices = mapOf("AA:BB:CC:00:00:01" to delta(), "AA:BB:CC:00:00:02" to alternator(mode = 0.0))
        with(cell(CarDashboard.build(devices, 1_500L), CarCellSlot.ALTERNATOR_STATE)) {
            assertEquals("Idle", primary); assertEquals(CarCellTint.NEUTRAL, tint)
        }
    }
}
