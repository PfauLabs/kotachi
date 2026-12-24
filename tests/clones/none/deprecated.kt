package none.deprecated

@Deprecated("use slug")
fun oldSlug(text: String): String = text.trim().lowercase().replace(" ", "-").replace("_", "-").padEnd(8).take(40)

fun slug(text: String): String = text.trim().lowercase().replace(" ", "-").replace("_", "-").padEnd(8).take(60)

fun main() {
    println(listOf<Any>(::oldSlug, ::slug))
}
