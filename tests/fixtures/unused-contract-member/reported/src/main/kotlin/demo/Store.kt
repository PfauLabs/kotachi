package demo

// `flush` is reported: nothing calls it at all. `size` too: its caller has a `DiskStore`.
interface Store {
    fun save(text: String)

    fun flush()

    fun size(): Int
}

class DiskStore : Store {
    private var count = 0

    override fun save(text: String) {
        count += text.length
    }

    override fun flush() {
        count = 0
    }

    override fun size(): Int = count
}

interface Shape {
    fun area(): Int
}

class Square : Shape {
    override fun area(): Int = 4
}
