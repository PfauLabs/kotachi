package none.directions

class Item(val prev: Item?, val next: Item?, val name: String)

fun prevNamed(item: Item): Item? {
    var at = item.prev
    while (at != null && at.name.isBlank() && at.name != item.name) at = at.prev
    return at
}

// Easier to read beside the other one.
fun nextNamed(item: Item): Item? {
    var at = item.next
    while (at != null && at.name.isBlank() && at.name != item.name) at = at.next
    return at
}

fun main() {
    println(listOf<Any?>(::prevNamed, ::nextNamed))
}
