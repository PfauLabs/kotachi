package none.moved

class Box(val items: MutableList<String>)

fun keep(box: Box): Int {
    println(box.items.size)
    var count = 0
    for (item in box.items) {
        if (item.isBlank()) continue
        count += item.trim().length * 2
        if (count > 50) break
    }
    return count
}

// The loops share statements that jump inside them.
fun drop(box: Box, limit: Int): List<String> {
    val out = ArrayList<String>()
    var count = limit
    for (item in box.items) {
        if (item.isBlank()) continue
        count += item.trim().length * 2
        if (count > 50) break
        out += item
    }
    return out
}

fun main() {
    println(listOf<Any>(::keep, ::drop))
}
