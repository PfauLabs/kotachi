package demo

fun main() {
    println(prefixOf("hello @wor"))
}

fun prefixOf(text: String): String? = text.lastIndexOf('@').takeIf { it >= 0 }?.let { text.substring(it + 1) }
