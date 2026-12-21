package demo

class Other {
    // Not reported: pads on the other side.
    fun render(row: String, by: String): String {
        val cells = row.split(by).map { it.trim() }.filter { it.isNotEmpty() }
        val width = cells.maxOfOrNull { it.length } ?: 0
        return cells.joinToString("\n") { it.padStart(width) + "|" }
    }
}
