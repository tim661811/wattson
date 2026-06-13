package dev.wattson.dashboard

/**
 * The alternator charger's mode, as reported by `alternator-charger:charger_mode`.
 * Single source of the labels for every surface: the phone/tablet dashboard uses
 * [longLabel] (the design titles the status tile with the full words), the Android
 * Auto cell uses [shortLabel] (a one-second glance wants the shortest honest word).
 */
enum class ChargerMode(val code: Int, val longLabel: String, val shortLabel: String) {
    IDLE(0, "Idle", "Idle"),
    CHARGING(1, "Charging", "Charging"),
    BATTERY_MAINTENANCE(2, "Battery maintenance", "Maintenance"),
    REVERSE_CHARGING(3, "Reverse charging", "Reverse");

    /** Idle means the charger is off; every other mode is actively moving power. */
    val isActive: Boolean get() = this != IDLE

    companion object {
        fun fromCode(code: Int): ChargerMode? = entries.find { mode -> mode.code == code }
    }
}
