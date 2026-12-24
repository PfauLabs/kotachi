package found.blocks

fun report(rows: List<String>, title: String): String {
    println(title)
    val cells = rows.flatMap { it.split(";") }.map { it.trim() }.filter { it.isNotEmpty() }
    val width = (cells.maxOfOrNull { it.length } ?: 0) + 2
    val body = cells.joinToString("\n") { it.padEnd(width) + "|" }
    return title + "\n" + body
}

fun export(lines: List<String>): Int {
    val parts = lines.flatMap { it.split(";") }.map { it.trim() }.filter { it.isNotEmpty() }
    val size = (parts.maxOfOrNull { it.length } ?: 0) + 2
    val text = parts.joinToString("\n") { it.padEnd(size) + "|" }
    println("exported")
    return text.length
}

fun main() {
    println(listOf<Any>(::report, ::export))
}
