package dev.wattson.dashboard

import dev.wattson.handler.Reading

/**
 * Computes new readings from existing ones (design L5 extension registry).
 * Providers receive the flattened "deviceId:readingKey" map and return new
 * entries in the "derived:<key>" namespace; the UI binds them like any other
 * reading. A provider whose inputs are absent returns an empty map.
 * Input keys use the same `"deviceId:readingKey"` space the device handlers produce.
 */
interface DerivedReadingProvider {
    val providerId: String

    fun derive(readingsByKey: Map<String, Reading>): Map<String, Reading>
}

/** Net battery flow for the Delta 3: positive = charging, negative = draining. */
class NetPowerProvider : DerivedReadingProvider {
    override val providerId = "net-power"

    override fun derive(readingsByKey: Map<String, Reading>): Map<String, Reading> {
        val inputPower = readingsByKey["delta-3-plus:input_power"] ?: return emptyMap()
        val outputPower = readingsByKey["delta-3-plus:output_power"] ?: return emptyMap()
        return mapOf(
            "derived:net_power" to Reading("net_power", "Net power", "W", inputPower.value - outputPower.value),
        )
    }
}

/** The registered providers; contributors add a provider class and an entry here. */
object DerivedReadingRegistry {
    private val providers: List<DerivedReadingProvider> = listOf(
        NetPowerProvider(),
    )

    /**
     * The input map plus every provider's derived entries. Providers are applied in
     * registration order over the accumulated map, so later providers may build on
     * earlier providers' outputs. A provider must not emit a key that a raw reading
     * or another provider already owns: the merge is last-wins, so a collision
     * silently overwrites the earlier value.
     */
    fun applyAll(readingsByKey: Map<String, Reading>): Map<String, Reading> =
        providers.fold(readingsByKey) { accumulated, provider -> accumulated + provider.derive(accumulated) }
}
