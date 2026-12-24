package none.receivers

fun localFirst(x: Int, y: Int): Int {
    class Box(val n: Int) {
        fun doubled(): Int = n * 2 + 1
    }
    val a = Box(x)
    val b = Box(y)
    return a.doubled() + a.n * 3 + b.n
}

// The members of the other box.
fun localSecond(x: Int, y: Int): Int {
    class Box(val n: Int) {
        fun doubled(): Int = n * 2 + 1
    }
    val a = Box(x)
    val b = Box(y)
    return b.doubled() + b.n * 3 + a.n
}

fun main() {
    println(listOf<Any>(::localFirst, ::localSecond))
}
