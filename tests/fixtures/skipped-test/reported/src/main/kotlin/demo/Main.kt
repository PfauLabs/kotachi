package demo

fun main() {
    println(parse("1"))
}

fun parse(text: String): Int = text.toInt()
