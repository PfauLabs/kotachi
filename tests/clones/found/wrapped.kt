package found.wrapped

fun total(rows: List<String>, from: Int): Int {
    val known = rows.drop(from).filter { it.isNotBlank() }.map { it.trim().length }
    if (known.isEmpty()) return 0
    return known.sum() * 3 + known.max() - known.min()
}

// Does one thing more with the rows.
fun distinctTotal(rows: List<String>, from: Int): Int {
    val known = rows.drop(from).filter { it.isNotBlank() }.map { it.trim().length }.distinct()
    if (known.isEmpty()) return 0
    return known.sum() * 3 + known.max() - known.min()
}

fun main() {
    println(listOf<Any?>(total(listOf("a"), 0), distinctTotal(listOf("a"), 0)))
}
