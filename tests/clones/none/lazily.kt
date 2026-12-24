package none.lazily

fun first(labels: List<String>): Int {
    var count = 0
    val total = lazy { count += labels.map { it.trim() }.filter { it.isNotEmpty() }.sumOf { it.length * 2 + 1 } }
    println(labels.joinToString().trim().padStart(8))
    total.value
    return count
}

// `lazy` runs its lambda after the block, on the `count` of this function.
fun second(labels: List<String>, start: Int): Int {
    var count = start
    val total = lazy { count += labels.map { it.trim() }.filter { it.isNotEmpty() }.sumOf { it.length * 2 + 1 } }
    println(labels.joinToString().trim().padStart(8))
    count += start
    total.value
    return count * 3
}

fun main() {
    println(listOf<Any>(::first, ::second))
}
