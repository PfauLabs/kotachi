package none.results

private fun store(list: MutableList<String>, s: String) {
    list.add(s.trim().lowercase().padStart(10).replace(" ", "-"))
}

// `store` gives no value.
fun isStored(list: MutableList<String>, s: String): Boolean {
    val added = list.add(s.trim().lowercase().padStart(10).replace(" ", "-"))
    return added
}

private fun shorten(s: String): String? =
    s.trim().lowercase().padStart(10).replace("_", "-").removePrefix("-").take(20)

// The result of `shorten` may be null.
fun width(s: String): Int {
    val clean = s.trim().lowercase().padStart(10).replace("_", "-").removePrefix("-").take(20)
    return clean.length
}

private suspend fun slug(s: String): String =
    s.trim().uppercase().replace(" ", "-").replace("_", "-").padStart(12).removePrefix("-").take(40)

// The lambda cannot call a `suspend` function.
suspend fun later(items: List<String>): () -> String {
    val first = items.first()
    return { first.trim().uppercase().replace(" ", "-").replace("_", "-").padStart(12).removePrefix("-").take(40) }
}

fun main() {
    println(listOf<Any>(::store, ::isStored, ::shorten, ::width, ::slug, ::later))
}
