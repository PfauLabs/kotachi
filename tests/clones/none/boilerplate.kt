package none.boilerplate

class Point(private val x: Int, private val y: Int, private val label: String) {
    // Everyone writes these alike; a base class for them is worse than the copies.
    override fun hashCode(): Int = 31 * (31 * (31 * 17 + x.hashCode()) + y.hashCode()) + label.trim().hashCode()
}

class Size(private val x: Int, private val y: Int, private val label: String) {
    override fun hashCode(): Int = 31 * (31 * (31 * 17 + x.hashCode()) + y.hashCode()) + label.trim().hashCode()
}

fun main() {
    println(setOf(Point(1, 2, "a"), Size(1, 2, "a")))
}
