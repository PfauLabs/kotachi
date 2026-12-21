package demo

import kotlin.test.Test
import kotlin.test.assertEquals

class StatusTest {
    @Test
    fun describesStale() {
        assertEquals("stale 1", show(Stale(1)))
    }
}
