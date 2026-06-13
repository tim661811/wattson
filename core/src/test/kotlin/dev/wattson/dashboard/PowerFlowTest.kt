package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals

class PowerFlowTest {
    @Test
    fun classifiesClearlyPositiveAsCharging() {
        assertEquals(PowerFlow.CHARGING, PowerFlowClassifier.classify(245.0))
    }

    @Test
    fun classifiesClearlyNegativeAsDraining() {
        assertEquals(PowerFlow.DRAINING, PowerFlowClassifier.classify(-42.0))
    }

    @Test
    fun classifiesTheNeutralBandAsSteady() {
        // The exact case Tim flagged: 0 W must not read as charging.
        assertEquals(PowerFlow.STEADY, PowerFlowClassifier.classify(0.0))
        assertEquals(PowerFlow.STEADY, PowerFlowClassifier.classify(3.0))
        assertEquals(PowerFlow.STEADY, PowerFlowClassifier.classify(-4.0))
    }
}
