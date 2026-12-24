package none.moved

fun keep(items: List<String>): Int {
    println(items.size)
    var count = 0
    for (item in items) {
        if (item.isBlank() || item.trim().length > 40) continue
        count += item.trim().length * 2 + item.count { it == 'a' }
        if (count > 50 && item.first() != '-') break
    }
    return count
}

// The loops share statements that jump inside them.
fun drop(items: List<String>, limit: Int): List<String> {
    val out = ArrayList<String>()
    var count = limit
    for (item in items) {
        if (item.isBlank() || item.trim().length > 40) continue
        count += item.trim().length * 2 + item.count { it == 'a' }
        if (count > 50 && item.first() != '-') break
        out += item
    }
    return out
}

fun main() {
    println(listOf<Any>(::keep, ::drop))
}
