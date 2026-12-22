package demo

// `skipped` is reported: it is computed and lost. `checked` too: only a test looks at it.
data class Report(val files: Int, val skipped: List<String>, val checked: Int)

fun scan(paths: List<String>): Report {
    val skipped = paths.filter { it.endsWith(".kts") }
    return Report(files = paths.size, skipped = skipped, checked = paths.size - skipped.size)
}

data class Point(val x: Int, val y: Int)

fun route(point: Point): Int = point.x * 31 + point.y

// Read by destructuring.
data class Pair2(val left: String, val right: String)

// Reported: `weight` of an enum entry is never read.
enum class Level(val label: String, val weight: Int) {
    LOW("low", 1),
    HIGH("high", 2),
}

// A map key: its properties are read by `equals` and `hashCode`.
data class CacheKey(val name: String, val version: Int)

// Printed as a whole.
data class Summary(val count: Int, val status: String)
