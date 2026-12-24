package found.outer

class Outer(private val base: Int) {
    private fun scale(x: Int): Int = x * base + 1

    // Only code in `Outer` has its `scale`.
    inner class Sums {
        fun compute(items: List<Int>): Int = items.map { scale(it) }.filter { it > 0 }.sum() * 2 + base + 10
    }

    inner class Means {
        fun compute(items: List<Int>): Int = items.map { scale(it) }.filter { it > 0 }.sum() * 2 + base + 20
    }
}

fun main() {
    println(listOf<Any>(Outer(1).Sums().compute(listOf(1)), Outer(1).Means().compute(listOf(1))))
}
