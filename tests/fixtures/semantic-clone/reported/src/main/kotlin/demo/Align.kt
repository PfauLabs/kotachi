package demo

fun align(text: String, sep: String): String {
    val parts = text.split(sep).map { it.trim() }.filter { it.isNotEmpty() }
    val longest = parts.maxOfOrNull { it.length } ?: 0
    return parts.joinToString("\n") { it.padEnd(longest) + "|" }
}
