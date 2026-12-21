package demo

class Table {
    // Reported: `align` with its locals renamed.
    fun pad(row: String, by: String): String {
        val cells = row.split(by).map { it.trim() }.filter { it.isNotEmpty() }
        // The widest cell.
        val width = cells.maxOfOrNull { it.length } ?: 0
        return cells.joinToString("\n") { it.padEnd(width) + "|" }
    }
}
