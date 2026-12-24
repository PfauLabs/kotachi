package none.narrowed

private fun size(name: String?): Int {
    val known = requireNotNull(name)
    return known.trim().lowercase().padStart(8).length
}

// The code after the check needs it: `name` is not null there.
fun label(name: String?): String {
    val known = requireNotNull(name)
    val size = known.trim().lowercase().padStart(8).length
    return "${name.length}:$size"
}

fun first(name: String?, tags: List<String>): String {
    if (name == null) error("missing")
    val clean = tags.map { it.trim() }.filter { it.isNotEmpty() }.sorted()
    return "${name.length}:${clean.size}"
}

fun main() {
    println(listOf<Any>(::size, ::label, ::first))
}
