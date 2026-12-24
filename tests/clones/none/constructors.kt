package none.constructors

class Box {
    val text: String

    constructor(n: Int) {
        text = "i:$n"
    }

    constructor(s: String) {
        text = "s:$s"
    }
}

// No type parameter can choose the constructor.
fun numbers(all: List<Int>): List<String> =
    all.map { Box(it).text.trim().lowercase().padStart(4) }.filter { it.isNotEmpty() }

fun texts(all: List<String>): List<String> =
    all.map { Box(it).text.trim().lowercase().padStart(4) }.filter { it.isNotEmpty() }

fun main() {
    println(listOf<Any>(::numbers, ::texts))
}
