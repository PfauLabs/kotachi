package found.result

fun first(rows: List<String>, title: String): String {
    if (rows.size > 100) {
        println("too many for $title")
        return title.repeat(rows.size).reversed().substringAfter('x')
    }

    check(title.first() != '-') { "$title starts with a dash" }
    val body = rows.map { it.trim() }.filter { it.isNotEmpty() }.sorted().joinToString("\n") { "- $it" }
    return title.uppercase().padEnd(20, '=') + "\n" + body.ifEmpty { "nothing" }
}

fun second(rows: List<String>, title: String, log: MutableList<String>): String {
    for (row in rows) {
        log += row
    }

    val body = rows.map { it.trim() }.filter { it.isNotEmpty() }.sorted().joinToString("\n") { "- $it" }
    return title.uppercase().padEnd(20, '=') + "\n" + body.ifEmpty { "nothing" }
}

fun main() {
    println(listOf<Any>(::first, ::second))
}
