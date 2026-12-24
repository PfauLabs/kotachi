package found.suspends

// Neither needs `suspend` for what they share.
suspend fun loadAsync(names: List<String>): List<String> {
    val clean = names.map { it.trim() }.filter { it.isNotEmpty() }.sorted()
    println(clean.size.toString().padStart(4) + clean.joinToString())
    return clean.distinct().take(10)
}

fun load(names: List<String>): List<String> {
    val clean = names.map { it.trim() }.filter { it.isNotEmpty() }.sorted()
    println(clean.size.toString().padStart(3) + clean.joinToString())
    return clean.distinct().take(20)
}

fun main() {
    println(listOf<Any>(::loadAsync, ::load))
}
