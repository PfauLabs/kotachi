package none.later

private val pending = ArrayList<() -> Unit>()

fun onClick(action: () -> Unit) {
    pending += action
}

// The lambda runs after the function: a copy of `count` would never change.
fun counter(labels: List<String>): Int {
    var count = 0
    val clean = labels.map { it.trim() }.filter { it.isNotEmpty() }.sorted()
    onClick { count += clean.size * 2 + clean.sumOf { it.length } }
    println(clean.joinToString(",") { it.lowercase() }.padStart(20))
    pending.forEach { it() }
    return count
}

fun meter(names: List<String>, start: Int): String {
    println(start)
    var count = start
    val clean = names.map { it.trim() }.filter { it.isNotEmpty() }.sorted()
    onClick { count += clean.size * 2 + clean.sumOf { it.length } }
    println(clean.joinToString(",") { it.lowercase() }.padStart(20))
    pending.forEach { it() }
    return "now $count"
}

fun main() {
    println(listOf<Any>(::counter, ::meter))
}
