package found.loopend

fun first(next: () -> String?): Int {
    var total = 0
    do {
        val item = next()
        if (item != null) total += item.trim().length * 2
        println("read " + total.toString().padStart(4))
    } while (item != null)
    return total
}

// The condition is on a local of the body, by another name.
fun second(next: () -> String?): Int {
    var total = 0
    do {
        val line = next()
        if (line != null) total += line.trim().length * 2
        println("read " + total.toString().padStart(4))
    } while (line != null)
    return total
}

fun main() {
    println(listOf<Any>(::first, ::second))
}
