package dev.wattson.state

import kotlin.test.Test
import kotlin.test.assertEquals

class ReconnectBackoffTest {
    @Test
    fun doublesUpToTheCapAndStaysThere() {
        val backoff = ReconnectBackoff()

        val delays = (1..7).map { backoff.nextDelayMillis() }

        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), delays)
    }

    @Test
    fun resetStartsTheSequenceOver() {
        val backoff = ReconnectBackoff()
        backoff.nextDelayMillis()
        backoff.nextDelayMillis()

        backoff.reset()

        assertEquals(1_000L, backoff.nextDelayMillis())
    }
}
