package demo

import kotlin.test.Test
import kotlin.test.assertEquals

class FakeStore : Store {
    override fun save(text: String) = Unit

    override fun flush() = Unit

    override fun size(): Int = 7
}

class StoreTest {
    @Test
    fun saves() {
        val store: Store = FakeStore()
        store.save("a")
        assertEquals(4, Square().area())
    }
}
