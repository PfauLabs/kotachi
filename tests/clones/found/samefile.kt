package found.samefile

class Table {
    fun pad(row: String): String {
        val cells = row.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return cells.joinToString("|") { it.padEnd(10) }
    }
}

fun align(text: String): String {
    val parts = text.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    return parts.joinToString("|") { it.padEnd(10) }
}

fun main() {
    println(listOf<Any>(Table::pad, ::align))
}
