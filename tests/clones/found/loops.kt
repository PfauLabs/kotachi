package found.loops

// `forEach` runs its lambda at once, so the sum can come back as the result.
fun total(rows: List<String>): Int {
    var sum = 0
    val clean = rows.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    clean.forEach { sum += it.length * 2 + it.count { c -> c == 'a' } }
    println("total")
    return sum
}

fun weight(items: List<String>, base: Int): String {
    println("weight")
    var sum = base
    val tidy = items.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    tidy.forEach { sum += it.length * 2 + it.count { c -> c == 'a' } }
    return "w$sum"
}

fun main() {
    println(listOf<Any>(::total, ::weight))
}
