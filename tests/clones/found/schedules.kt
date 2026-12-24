package found.schedules

class Daily {
    companion object {
        private const val HOUR = 21

        private fun next(day: Int): Int = day * 24 + HOUR

        fun sync(days: List<Int>, isOn: Boolean): String {
            val runs = if (isOn) days.map { next(it) }.filter { it > 0 }.sorted() else emptyList()
            return runs.joinToString(",", "[", "]") { it.toString().padStart(4) }.ifEmpty { "off" }
        }
    }
}

class Weekly {
    companion object {
        private const val HOUR = 10

        private fun next(day: Int): Int = day * 168 + HOUR

        // Its `next` is another one: the shared function takes it.
        fun sync(days: List<Int>, isOn: Boolean): String {
            val runs = if (isOn) days.map { next(it) }.filter { it > 0 }.sorted() else emptyList()
            return runs.joinToString(",", "[", "]") { it.toString().padStart(4) }.ifEmpty { "off" }
        }
    }
}

open class Parser {
    protected open fun marks(): List<String> = listOf("a:")

    open fun amount(text: String): Int? {
        val clean = marks().fold(text.trim().lowercase()) { rest, mark -> rest.removePrefix(mark) }
        return clean.replace(" ", "").replace(",", "").toIntOrNull()?.coerceAtLeast(0)
    }
}

// Extends the class that has the code already.
class LocalParser : Parser() {
    override fun marks(): List<String> = listOf("b:")

    fun fee(text: String): Int? {
        val clean = marks().fold(text.trim().lowercase()) { rest, mark -> rest.removePrefix(mark) }
        return clean.replace(" ", "").replace(",", "").toIntOrNull()?.coerceAtLeast(1)
    }
}

fun main() {
    println(listOf<Any?>(Daily.sync(listOf(1), true), Weekly.sync(listOf(1), true), Parser().amount("1"), LocalParser().fee("1")))
}
