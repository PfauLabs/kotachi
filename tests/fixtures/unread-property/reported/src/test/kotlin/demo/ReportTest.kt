package demo

import kotlin.test.Test
import kotlin.test.assertEquals

class ReportTest {
    @Test
    fun countsCheckedFiles() {
        assertEquals(1, scan(listOf("a.kt", "b.kts")).checked)
    }
}
