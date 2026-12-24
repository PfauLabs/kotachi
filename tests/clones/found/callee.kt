package found.callee

private fun quote(text: String): String = "'$text'"
private fun wrap(text: String): String = "[$text]"

fun quoted(names: List<String>): String {
    val clean = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    val width = clean.maxOfOrNull { it.length } ?: 0
    return clean.joinToString("\n") { quote(it.padEnd(width)) }
}

fun wrapped(items: List<String>): String {
    val tidy = items.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    val size = tidy.maxOfOrNull { it.length } ?: 0
    return tidy.joinToString("\n") { wrap(it.padEnd(size)) }
}

fun main() {
    println(listOf<Any>(::quoted, ::wrapped))
}
