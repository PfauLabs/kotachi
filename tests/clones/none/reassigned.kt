package none.reassigned

fun label(text: String, width: Int): String =
    (text.trim().lowercase() + "-" + text.length).padStart(width).padEnd(width * 2).replace(" ", ".")

// `word` changes between the two uses.
fun changing(first: String): String {
    var word = first
    return (
        word.trim().lowercase() + "-" + run {
            word += "!"
            word
        }.length
        ).padStart(4).padEnd(4 * 2).replace(" ", ".")
}

fun main() {
    println(listOf<Any>(::label, ::changing))
}
