package found.receiver

class Links(private val prefix: String) {
    // The call names the extension's receiver; the class is the caller's own.
    fun List<String>.links(sorted: Boolean): String {
        val rows = map { prefix + it.trim().lowercase() }.filter { it.length > 3 }
        return (if (sorted) rows.sorted() else rows).joinToString("\n", prefix = "<", postfix = ">")
    }

    fun List<String>.links(): String {
        val rows = map { prefix + it.trim().lowercase() }.filter { it.length > 3 }
        return (if (true) rows.sorted() else rows).joinToString("\n", prefix = "<", postfix = ">")
    }

    fun all(names: List<String>): String = names.links() + names.links(sorted = false)
}

fun main() {
    println(Links("/").all(listOf("a")))
}
