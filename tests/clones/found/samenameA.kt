package found.samename

private fun normalize(text: String): String = text.trim().lowercase().replace(" ", "-").replace("_", "-").padStart(12)

fun one(text: String): String = normalize(text)

fun main() {
    println(listOf<Any>(::one, ::two))
}
