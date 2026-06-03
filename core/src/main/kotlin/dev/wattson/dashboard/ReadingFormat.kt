package dev.wattson.dashboard

import java.util.Locale

/**
 * Display formatting for reading values. Locale.ROOT on purpose: the Phase 1
 * spike formatted with the device locale and produced "98,6 %" on a Dutch
 * phone; dashboard values use a decimal point everywhere.
 */
object ReadingFormat {
    /** Above this many minutes the device is reporting "effectively never". */
    private const val MINUTES_CAP = 99 * 60

    fun value(rawValue: Double): String =
        if (rawValue == rawValue.toLong().toDouble()) {
            rawValue.toLong().toString()
        } else {
            String.format(Locale.ROOT, "%.1f", rawValue)
        }

    fun minutes(rawMinutes: Double): String {
        val totalMinutes = rawMinutes.toLong()
        if (totalMinutes >= MINUTES_CAP) return "99+ h"
        val hours = totalMinutes / 60
        val minutesPart = totalMinutes % 60
        return if (hours == 0L) "$minutesPart min" else "$hours h $minutesPart min"
    }
}
