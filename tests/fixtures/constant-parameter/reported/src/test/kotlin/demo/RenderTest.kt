package demo

import kotlin.test.Test
import kotlin.test.assertEquals

class RenderTest {
    @Test
    fun retries() {
        assertEquals("rr", retry("r", again = true))
    }
}
