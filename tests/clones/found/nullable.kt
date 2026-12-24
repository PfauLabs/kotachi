package found.nullable

private fun save(rows: List<String>, where: (() -> Boolean)?, limit: Int): Int =
    if (where == null || where()) rows.size.coerceAtMost(limit) else 0

fun updateSome(rows: List<String>, where: () -> Boolean): Int {
    val clean = rows.map { it.trim() }.filter { it.isNotEmpty() }
    require(clean.size < 100) { "too many rows" }
    return save(clean, where, clean.size * 2)
}

fun updateAll(rows: List<String>): Int {
    val clean = rows.map { it.trim() }.filter { it.isNotEmpty() }
    require(clean.size < 100) { "too many rows" }
    return save(clean, null, clean.size * 2)
}

fun main() {
    println(listOf<Any>(::updateSome, ::updateAll))
}
