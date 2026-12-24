package none.facts

fun isNarrow(width: Int, height: Int): Boolean = width in 1..40 && height > 0 && width * 3 < height + 100

fun isWide(width: Int, height: Int): Boolean = width in 1..900 && height > 0 && width * 8 < height + 100

fun main() {
    println(listOf<Any>(::isNarrow, ::isWide))
}
