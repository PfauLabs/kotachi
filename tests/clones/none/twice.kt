package none.twice

fun area(side: Int): String = (side * side + side.coerceAtLeast(2)).toString().trim().padStart(8).uppercase()

private val queue = ArrayDeque(listOf(1, 2, 3))

// Takes three items where `area` would take one.
fun drained(): String = (queue.removeFirst() * queue.removeFirst() + queue.removeFirst().coerceAtLeast(2))
    .toString().trim().padStart(8).uppercase()

fun main() {
    println(listOf<Any>(::area, ::drained))
}
