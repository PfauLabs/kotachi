package found.changing

fun fill(list: MutableList<String>, message: String): Int {
    list.add("a")
    list.add("b")
    if (list.size > 9) list.clear()
    println(message.trim().uppercase().padEnd(4))
    return list.size * 2 + 1
}

// Not a call of `fill`: the text of the list before it is another one.
fun report(list: MutableList<String>): Int {
    list.add("a")
    list.add("b")
    if (list.size > 9) list.clear()
    println("now: $list".trim().uppercase().padEnd(4))
    return list.size * 2 + 1
}

fun main() {
    println(listOf<Any>(::fill, ::report))
}
