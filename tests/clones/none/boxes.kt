package none.boxes

class Bag(private val items: List<Int>) {
    operator fun iterator(): Cursor = Cursor(items)
}

class Cursor(val items: List<Int>) {
    var at = 0

    operator fun hasNext(): Boolean = at < items.size
}

object Plain {
    operator fun Cursor.next(): Int = items[at++]

    fun sum(bag: Bag): Int {
        var total = 0
        for (x in bag) {
            if (x > 0) total += x * 2 + 1
        }
        return total
    }
}

object Scaled {
    operator fun Cursor.next(): Int = items[at++] * 10

    // The loop calls the other `next`.
    fun sum(bag: Bag): Int {
        var total = 0
        for (x in bag) {
            if (x > 0) total += x * 2 + 1
        }
        return total
    }
}

fun main() {
    println(listOf<Any>(Plain.sum(Bag(listOf(1))), Scaled.sum(Bag(listOf(1)))))
}
