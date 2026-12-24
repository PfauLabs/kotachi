package none.leaves

// Both leave the function from the middle of what they share.
fun early(words: List<String>): Int {
    val clean = words.map { it.trim() }.filter { it.isNotEmpty() }
    if (clean.size < 2 || clean.first() == clean.last()) return -1
    val width = clean.maxOf { it.length } + clean.minOf { it.length } * 2
    println("early $width")
    return width
}

fun late(words: List<String>, bonus: Int): String {
    check(bonus > 0)
    val clean = words.map { it.trim() }.filter { it.isNotEmpty() }
    if (clean.size < 2 || clean.first() == clean.last()) return "none"
    val width = clean.maxOf { it.length } + clean.minOf { it.length } * 2
    return "x".repeat(width + bonus)
}

fun main() {
    println(listOf<Any>(::early, ::late))
}
