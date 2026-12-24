package none.catches

fun parse(text: String): Int = try {
    text.trim().removePrefix("#").toInt() * 2 + 1
} catch (e: NumberFormatException) {
    -1
}

fun load(text: String): Int {
    val number = try {
        text.trim().removePrefix("#").toInt() * 2 + 1
    } catch (e: IllegalStateException) {
        -1
    }
    return number + 10
}

fun main() {
    println(listOf<Any>(::parse, ::load))
}
