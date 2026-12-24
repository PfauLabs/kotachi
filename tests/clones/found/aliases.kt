package found.aliases

typealias Address = Triple<String, String, Int>

fun first(kind: String, name: String): Address =
    Address(kind.trim().lowercase().removePrefix("k:"), name.trim().lowercase().removePrefix("n:"), name.length)

fun second(kind: String, name: String): Triple<String, String, Int> =
    Triple(kind.trim().lowercase().removePrefix("k:"), name.trim().lowercase().removePrefix("n:"), name.length)

fun main() {
    println(listOf<Any>(::first, ::second))
}
