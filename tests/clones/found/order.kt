package found.order

private var calls = 0

fun next(): Int = ++calls

// `next()` has to run after the reset, so it goes in as a function.
fun afterReset(step: Int): String {
    calls = 0
    val total = step * 3 + 7
    val text = "total $total of $calls"
    return text.trim().lowercase().replace(" ", "-") + total.toString().padStart(4)
}

fun usesNext(): String {
    calls = 0
    val total = next() * 3 + 7
    val text = "total $total of $calls"
    return text.trim().lowercase().replace(" ", "-") + total.toString().padStart(4)
}

fun main() {
    println(listOf<Any>(::next, ::afterReset, ::usesNext))
}
