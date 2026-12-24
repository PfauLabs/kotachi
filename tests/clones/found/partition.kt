package found.partition

fun first(s: String): String {
    val start = s.trim().removePrefix("a").padStart(6)
    return start + ":" + start.removeSuffix("a").lowercase().replace(" ", "-")
}

fun second(s: String): String {
    val start = s.trim().removePrefix("b").padStart(6)
    return start + ":" + start.removeSuffix("b").lowercase().replace(" ", "-")
}

// The prefix and the suffix are two parameters because of this one.
fun third(s: String): String {
    val start = s.trim().removePrefix("c").padStart(6)
    return start + ":" + start.removeSuffix("a").lowercase().replace(" ", "-")
}

fun main() {
    println(listOf<Any>(::first, ::second, ::third))
}
