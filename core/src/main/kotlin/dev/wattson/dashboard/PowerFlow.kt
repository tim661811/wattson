package dev.wattson.dashboard

/**
 * Which way the power station's charge is moving, derived from net power.
 * A small neutral band around zero is STEADY: a battery that is neither
 * meaningfully filling nor draining should not claim either (and its
 * time-to-full / time-to-empty is meaningless).
 */
enum class PowerFlow {
    CHARGING,
    DRAINING,
    STEADY,
}

object PowerFlowClassifier {
    /** Below this magnitude (watts) the flow reads as STEADY, not charging/draining. */
    const val NEUTRAL_THRESHOLD_WATTS = 5.0

    fun classify(netPowerWatts: Double): PowerFlow = when {
        netPowerWatts > NEUTRAL_THRESHOLD_WATTS -> PowerFlow.CHARGING
        netPowerWatts < -NEUTRAL_THRESHOLD_WATTS -> PowerFlow.DRAINING
        else -> PowerFlow.STEADY
    }
}
