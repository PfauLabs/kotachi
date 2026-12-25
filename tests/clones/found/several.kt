package found.several

fun report(lines: List<String>): String {
    val known = lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
    require(known.size <= 100) { "too many lines: ${known.size}" }
    val longest = known.maxByOrNull { it.length }.orEmpty().uppercase()
    println("report")
    return longest.padEnd(known.size)
}

// Needs both values too.
fun check(lines: List<String>): Boolean {
    val known = lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
    require(known.size <= 100) { "too many lines: ${known.size}" }
    val longest = known.maxByOrNull { it.length }.orEmpty().uppercase()
    return longest.length > 80 || longest in known
}

fun main() {
    println(listOf<Any?>(report(listOf("a")), check(listOf("a"))))
}
