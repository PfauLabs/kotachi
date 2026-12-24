package none.overloads

fun write(value: Int): String = "i$value"
fun write(value: Long): String = "l$value"

// Equal text, another function each time and arithmetic on two types of numbers.
fun ints(values: List<Int>): String {
    val doubled = values.map { it * 2 }.filter { it > 10 }
    return doubled.joinToString { write(it) } + write(doubled.fold(0) { a, b -> a + b - 1 })
}

fun longs(values: List<Long>): String {
    val doubled = values.map { it * 2 }.filter { it > 10 }
    return doubled.joinToString { write(it) } + write(doubled.fold(0L) { a, b -> a + b - 1 })
}

fun main() {
    println(listOf<Any>(::ints, ::longs))
}
