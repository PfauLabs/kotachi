package none.facts

// Two facts about sizes, which are easier to read apart.
fun isNarrow(width: Int, height: Int): Boolean =
    width in 1..40 && width * 3 < height + 100 && height % 2 == 0

fun isWide(width: Int, height: Int): Boolean =
    width in 1..900 && width * 3 < height + 100 && height % 2 == 0

fun main() {
    println(listOf<Any>(::isNarrow, ::isWide))
}
