package dev.wattson.handler

/**
 * The registered [DeviceHandler]s. This list is the contributor-facing extension
 * point from the design: support for a new EcoFlow device is one new handler class
 * plus one entry here.
 */
object DeviceHandlerRegistry {
    private val handlers: List<DeviceHandler> = listOf(
        Delta3PlusHandler(),
        AlternatorChargerHandler(),
    )

    fun handlerFor(serial: String): DeviceHandler? = handlers.firstOrNull { it.matches(serial) }

    val all: List<DeviceHandler> get() = handlers
}
