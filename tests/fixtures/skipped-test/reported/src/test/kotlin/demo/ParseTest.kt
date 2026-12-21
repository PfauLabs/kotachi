package demo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ParseTest {
    @Test
    fun parses() = assertEquals(1, parse("1"))

    // Reported: returns the exception.
    @Test
    fun rejectsText() = assertThrows<NumberFormatException> { parse("x") }

    // Reported: private.
    @Test
    private fun parsesZero() {
        assertEquals(0, parse("0"))
    }

    private fun helper(): Int = 1

    @Test
    fun usesHelper() {
        assertEquals(helper(), parse("1"))
    }
}
