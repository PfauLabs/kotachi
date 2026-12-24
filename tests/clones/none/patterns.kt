package none.patterns

fun inRange(x: Int, list: List<Int>): String = when (x) {
    in list -> "matched: " + list.joinToString(",") + "!"
    else -> "other: " + list.joinToString(",") + "?"
}

fun notInRange(x: Int, list: List<Int>): String = when (x) {
    !in list -> "matched: " + list.joinToString(",") + "!"
    else -> "other: " + list.joinToString(",") + "?"
}

fun main() {
    println(listOf<Any>(::inRange, ::notInRange))
}
