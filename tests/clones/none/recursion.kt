package none.recursion

fun product(n: Int): Int {
    if (n <= 1) return 1
    return n * product(n - 1) + (n - 1) * 2
}

// Each step prints: a call of `product` would print once.
fun loud(n: Int): Int {
    println("step $n")
    if (n <= 1) return 1
    return n * loud(n - 1) + (n - 1) * 2
}

fun main() {
    println(listOf<Any>(::product, ::loud))
}
