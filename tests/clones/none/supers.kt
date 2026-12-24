package none.supers

open class Reader {
    open fun read(text: String): String = text
}

open class Writer {
    open fun read(text: String): String = text.reversed()
}

class DateReader : Reader() {
    // `super` is another class in each copy.
    override fun read(text: String): String =
        if (text.isBlank()) {
            "none".padStart(8).uppercase()
        } else {
            super.read(text.trim().lowercase().replace(" ", "-").replace("_", "-").take(40)).padEnd(4)
        }
}

class DateWriter : Writer() {
    override fun read(text: String): String =
        if (text.isBlank()) {
            "none".padStart(8).uppercase()
        } else {
            super.read(text.trim().lowercase().replace(" ", "-").replace("_", "-").take(40)).padEnd(4)
        }
}

fun main() {
    println(listOf(DateReader().read("a"), DateWriter().read("b")))
}
