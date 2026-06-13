package dev.wattson.dashboard

import dev.wattson.handler.Reading
import dev.wattson.state.ConnectionPhase
import dev.wattson.state.DeviceFleetStateStore
import dev.wattson.state.DeviceState

/** The five fixed car cells, in grid order. AC ports (design cell 03) is Phase 4. */
enum class CarCellSlot { BATTERY, ALTERNATOR_STATE, NET_FLOW, TIME_REMAINING, CAR_BATTERY }

/**
 * A tint hint for a cell. The Android Auto host owns the final color, so this is
 * best-effort: the renderer maps it onto a CarColor where the template allows.
 */
enum class CarCellTint { NEUTRAL, POSITIVE, NEGATIVE, CHARGING, MUTED }

/** A rendered car cell: plain data the Android Screen turns into a GridItem. */
data class CarCell(
    val slot: CarCellSlot,
    val primary: String,
    val secondary: String,
    val tint: CarCellTint,
    val isStale: Boolean,
    val isPlaceholder: Boolean,
)

/**
 * Builds the Android Auto grid from the same fleet state the phone renders. Pure
 * and JVM-tested: the car Screen calls this on every state emission (and on a 1 s
 * tick, so a frozen device crosses the staleness threshold without a new reading).
 */
object CarDashboard {
    private const val DELTA_ID = "delta-3-plus"
    private const val ALTERNATOR_ID = "alternator-charger"

    private const val KEY_BATTERY_SOC = "delta-3-plus:battery_soc"
    private const val KEY_NET_POWER = "derived:net_power"
    private const val KEY_CHARGE_REMAINING = "delta-3-plus:charge_remaining_minutes"
    private const val KEY_DISCHARGE_REMAINING = "delta-3-plus:discharge_remaining_minutes"
    private const val KEY_CHARGER_MODE = "alternator-charger:charger_mode"
    private const val KEY_CAR_BATTERY_VOLTAGE = "alternator-charger:car_battery_voltage"

    private enum class SourceState { PLACEHOLDER, FRESH, STALE }

    fun build(devices: Map<String, DeviceState>, nowMillis: Long): List<CarCell> {
        val flat = DeviceFleetStateStore.flattenReadings(devices)
        val delta = devices.values.find { device -> device.deviceId == DELTA_ID }
        val alternator = devices.values.find { device -> device.deviceId == ALTERNATOR_ID }
        return listOf(
            batteryCell(delta, flat, nowMillis),
            alternatorStateCell(alternator, flat, nowMillis),
            netFlowCell(delta, flat, nowMillis),
            timeRemainingCell(delta, flat, nowMillis),
            carBatteryCell(alternator, flat, nowMillis),
        )
    }

    private fun sourceState(device: DeviceState?, nowMillis: Long): SourceState {
        val lastReadingAt = device?.lastReadingAt ?: return SourceState.PLACEHOLDER
        val stale = device.phase != ConnectionPhase.AUTHENTICATED ||
            Staleness.isStale(lastReadingAt, nowMillis)
        return if (stale) SourceState.STALE else SourceState.FRESH
    }

    private fun batteryCell(delta: DeviceState?, flat: Map<String, Reading>, nowMillis: Long): CarCell {
        val state = sourceState(delta, nowMillis)
        val reading = flat[KEY_BATTERY_SOC]
        if (state == SourceState.PLACEHOLDER || reading == null) {
            return placeholder(CarCellSlot.BATTERY, "-", "Finding Delta 3 Plus")
        }
        return CarCell(
            CarCellSlot.BATTERY,
            primary = "${ReadingFormat.value(reading.value)} %",
            secondary = "Delta 3 Plus",
            tint = CarCellTint.NEUTRAL,
            isStale = state == SourceState.STALE,
            isPlaceholder = false,
        )
    }

    private fun alternatorStateCell(alternator: DeviceState?, flat: Map<String, Reading>, nowMillis: Long): CarCell {
        val state = sourceState(alternator, nowMillis)
        val reading = flat[KEY_CHARGER_MODE]
        if (state == SourceState.PLACEHOLDER || reading == null) {
            return placeholder(CarCellSlot.ALTERNATOR_STATE, "-", "Finding alternator")
        }
        val mode = ChargerMode.fromCode(reading.value.toInt())
        return CarCell(
            CarCellSlot.ALTERNATOR_STATE,
            primary = mode?.shortLabel ?: ReadingFormat.value(reading.value),
            secondary = "Alternator",
            tint = if (mode?.isActive == true) CarCellTint.CHARGING else CarCellTint.NEUTRAL,
            isStale = state == SourceState.STALE,
            isPlaceholder = false,
        )
    }

    private fun netFlowCell(delta: DeviceState?, flat: Map<String, Reading>, nowMillis: Long): CarCell {
        val state = sourceState(delta, nowMillis)
        val reading = flat[KEY_NET_POWER]
        if (state == SourceState.PLACEHOLDER || reading == null) {
            return placeholder(CarCellSlot.NET_FLOW, "-", "Net flow")
        }
        val tint = when (PowerFlowClassifier.classify(reading.value)) {
            PowerFlow.CHARGING -> CarCellTint.POSITIVE
            PowerFlow.DRAINING -> CarCellTint.NEGATIVE
            PowerFlow.STEADY -> CarCellTint.NEUTRAL
        }
        return CarCell(
            CarCellSlot.NET_FLOW,
            primary = ReadingFormat.signedWatts(reading.value),
            secondary = "Net flow",
            tint = tint,
            isStale = state == SourceState.STALE,
            isPlaceholder = false,
        )
    }

    private fun timeRemainingCell(delta: DeviceState?, flat: Map<String, Reading>, nowMillis: Long): CarCell {
        val state = sourceState(delta, nowMillis)
        if (state == SourceState.PLACEHOLDER) {
            return placeholder(CarCellSlot.TIME_REMAINING, "-", "Battery time")
        }
        // Charging shows time-to-full; steady and draining show time-to-empty (the
        // camper's "how long will it last"). Mirrors the phone's contextual time tile.
        val charging = flat[KEY_NET_POWER]?.let { netPower -> PowerFlowClassifier.classify(netPower.value) } == PowerFlow.CHARGING
        val minutesKey = if (charging) KEY_CHARGE_REMAINING else KEY_DISCHARGE_REMAINING
        val reading = flat[minutesKey]
            ?: return placeholder(CarCellSlot.TIME_REMAINING, "-", "Battery time")
        return CarCell(
            CarCellSlot.TIME_REMAINING,
            primary = ReadingFormat.minutes(reading.value),
            secondary = if (charging) "To full" else "To empty",
            tint = CarCellTint.NEUTRAL,
            isStale = state == SourceState.STALE,
            isPlaceholder = false,
        )
    }

    private fun carBatteryCell(alternator: DeviceState?, flat: Map<String, Reading>, nowMillis: Long): CarCell {
        val state = sourceState(alternator, nowMillis)
        val reading = flat[KEY_CAR_BATTERY_VOLTAGE]
        if (state == SourceState.PLACEHOLDER || reading == null) {
            return placeholder(CarCellSlot.CAR_BATTERY, "- V", "Finding alternator")
        }
        return CarCell(
            CarCellSlot.CAR_BATTERY,
            primary = "${ReadingFormat.value(reading.value)} V",
            secondary = "Car battery",
            tint = CarCellTint.NEUTRAL,
            isStale = state == SourceState.STALE,
            isPlaceholder = false,
        )
    }

    private fun placeholder(slot: CarCellSlot, primary: String, secondary: String) =
        CarCell(slot, primary, secondary, CarCellTint.MUTED, isStale = false, isPlaceholder = true)
}
