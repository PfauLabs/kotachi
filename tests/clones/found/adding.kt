package found.adding

fun first(items: List<String>, out: MutableList<String>): Int {
    val clean = items.map { it.trim() }.filter { it.isNotEmpty() }.sorted()
    out += clean.joinToString(",") { it.lowercase() }.padStart(10)
    println(out.size)
    return out.size * 2
}

// `out` is a `val` that the block adds to: it returns nothing.
fun second(items: List<String>, out: MutableList<String>, tag: String): String {
    println(tag)
    val clean = items.map { it.trim() }.filter { it.isNotEmpty() }.sorted()
    out += clean.joinToString(",") { it.lowercase() }.padStart(10)
    println(out.size)
    return tag + out.first()
}

fun main() {
    println(listOf<Any>(::first, ::second))
}
