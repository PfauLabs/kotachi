package found.overrides

open class Base {
    open fun first(x: Int): Int = (x * 2 + 1).coerceIn(0, 100) + x.toString().trim().padStart(4).length * 3

    open fun second(x: Int): Int = (x * 2 + 1).coerceIn(0, 100) + x.toString().trim().padStart(4).length * 3
}

class Sub : Base() {
    override fun first(x: Int): Int = 0
}

fun viaFirst(base: Base, x: Int): Int = base.first(x) * 3 + x.coerceIn(1, 9) + x.toString().trim().length

// No exact copy: a subclass may override one of the two.
fun viaSecond(base: Base, x: Int): Int = base.second(x) * 3 + x.coerceIn(1, 9) + x.toString().trim().length

fun main() {
    println(listOf<Any>(viaFirst(Sub(), 1), viaSecond(Sub(), 1)))
}
