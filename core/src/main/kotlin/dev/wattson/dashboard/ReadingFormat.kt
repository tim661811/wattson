package dev.wattson.dashboard

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Display formatting for reading values. Locale.ROOT on purpose: the Phase 1
 * spike formatted with the device locale and produced "98,6 %" on a Dutch
 * phone; dashboard values use a decimal point everywhere.
 */
object ReadingFormat {
    /**
     * Any value at or above 99 hours renders as "99+ h". That collapses the device's
     * huge "not applicable" sentinel (e.g. 143999 minutes) and a genuinely enormous
     * runtime into one string on purpose: for portable power gear both mean
     * "effectively never" to the user.
     */
    private const val MINUTES_CAP = 99 * 60

    fun value(rawValue: Double): String =
        if (rawValue == rawValue.toLong().toDouble()) {
            rawValue.toLong().toString()
        } else {
            String.format(Locale.ROOT, "%.1f", rawValue)
        }

    /** Net flow on the car: whole watts with an explicit sign, neither sign at zero. */
    fun signedWatts(rawValue: Double): String {
        val whole = rawValue.roundToLong()
        val sign = when {
            whole > 0 -> "+"
            whole < 0 -> "-"
            else -> ""
        }
        return "$sign${abs(whole)} W"
    }

    fun minutes(rawMinutes: Double): String {
        val totalMinutes = rawMinutes.toLong()
        if (totalMinutes >= MINUTES_CAP) return "99+ h"
        val hours = totalMinutes / 60
        val minutesPart = totalMinutes % 60
        return if (hours == 0L) "$minutesPart min" else "$hours h $minutesPart min"
    }
}
