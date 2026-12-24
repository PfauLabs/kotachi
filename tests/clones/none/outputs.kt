package none.outputs

fun left(rows: List<String>): String {
    val sizes = rows.map { it.trim().length }.filter { it > 0 }
    val low = sizes.minOrNull() ?: 0
    val high = sizes.maxOrNull() ?: 0
    val mean = sizes.sum() / sizes.size.coerceAtLeast(1)
    return "$low..$high ~ $mean"
}

// Needs three values of the shared statements.
fun right(rows: List<String>, unit: String): Int {
    println(unit.uppercase())
    val sizes = rows.map { it.trim().length }.filter { it > 0 }
    val low = sizes.minOrNull() ?: 0
    val high = sizes.maxOrNull() ?: 0
    val mean = sizes.sum() / sizes.size.coerceAtLeast(1)
    return low * high - mean
}

fun main() {
    println(listOf<Any>(::left, ::right))
}
