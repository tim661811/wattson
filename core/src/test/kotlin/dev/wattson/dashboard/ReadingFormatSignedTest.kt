package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingFormatSignedTest {
    @Test
    fun `signed watts carry an explicit plus, a minus, or neither at zero`() {
        assertEquals("+245 W", ReadingFormat.signedWatts(245.0))
        assertEquals("-180 W", ReadingFormat.signedWatts(-180.0))
        assertEquals("0 W", ReadingFormat.signedWatts(0.0))
        assertEquals("+3 W", ReadingFormat.signedWatts(2.6))
    }
}
