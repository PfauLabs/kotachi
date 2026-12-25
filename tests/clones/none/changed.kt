package none.changed

fun count(rows: List<String>): Int {
    var total = 1
    val known = rows.map { it.trim() }.filter { it.isNotEmpty() }
    total += known.sumOf { it.length * 2 }
    if (known.size > 9) println(total)
    return total + known.size
}

// Needs the changed `total` and `known`: a function gives no two things when one of them is a variable.
fun check(rows: List<String>): Boolean {
    var total = 5
    println(rows)
    val known = rows.map { it.trim() }.filter { it.isNotEmpty() }
    total += known.sumOf { it.length * 2 }
    if (known.size > 9) println(total)
    return total > 9 && known.isNotEmpty()
}

fun main() {
    println(listOf<Any?>(count(listOf("a")), check(listOf("a"))))
}
