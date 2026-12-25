package found.within

// One function has the same steps twice.
fun report(first: List<Int>, second: List<Int>): String {
    val text = StringBuilder()
    if (first.isNotEmpty()) {
        text.append(first.sum() / first.size).append(' ').append(first.max() - first.min()).append(';')
    }
    text.append("and").append('\n')
    if (second.isNotEmpty()) {
        text.append(second.sum() / second.size).append(' ').append(second.max() - second.min()).append(';')
    }
    return text.toString()
}

fun main() {
    println(listOf<Any?>(report(listOf(1), listOf(2))))
}
