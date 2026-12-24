package found.twins

class Cats(private val names: List<String>) {
    private var cached: String? = null

    fun render(): String {
        cached?.let { return it }
        val text = names.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ") { it.lowercase() }
        cached = text
        return text.ifEmpty { "no cats" }
    }
}

class Dogs(private val names: List<String>) {
    private var cached: String? = null

    fun render(): String {
        cached?.let { return it }
        val text = names.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ") { it.lowercase() }
        cached = text
        return text.ifEmpty { "no dogs" }
    }
}

fun main() {
    println(listOf<Any>(Cats::render, Dogs::render))
}
