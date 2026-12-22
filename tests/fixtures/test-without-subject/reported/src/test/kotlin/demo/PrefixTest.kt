package demo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// Reported: every test checks the copy below.
class PrefixTest {
    @Test
    fun findsPrefix() {
        assertEquals("wor", extract("hello @wor"))
    }

    @Test
    fun noPrefix() {
        assertNull(extract("hello"))
    }

    private fun extract(text: String): String? {
        val at = text.lastIndexOf('@')
        return if (at < 0) null else text.substring(at + 1)
    }
}

// Not reported: goes through a helper.
class HelperTest {
    @Test
    fun findsPrefix() {
        assertEquals("a", viaHelper("@a"))
    }
}

fun viaHelper(text: String): String? = prefixOf(text)

// `constant` is reported, `real` is not.
class MixedTest {
    @Test
    fun real() {
        assertEquals("b", prefixOf("@b"))
    }

    @Test
    fun constant() {
        assertEquals(4, 2 + 2)
    }
}

// Not reported: the subject is a property.
class PropertyTest {
    private val subject = prefixOf("@c")

    @Test
    fun hasPrefix() {
        assertEquals("c", subject)
    }
}
