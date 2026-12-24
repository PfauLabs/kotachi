package found.calls

object Strings {
    fun slug(text: String): String = text.trim().lowercase().replace(" ", "~").replace("_", "~").take(40)
}

private fun String.tag(): String {
    val clean = trim().uppercase()
    return clean.replace(".", "+").replace("/", "+").replace(":", "+").take(25)
}

class Parser {
    companion object {
        fun clean(text: String): String = text.trim().lowercase().replace(" ", "=").replace("_", "=").take(20)
    }
}

fun path(folder: String): String =
    "/" + folder.trim().lowercase().replace(" ", "~").replace("_", "~").take(40) + "/index"

fun label(a: String, b: String): String {
    val clean = (a + b).trim().uppercase()
    return clean.replace(".", "+").replace("/", "+").replace(":", "+").take(25)
}

fun title(name: String): String =
    "[" + name.trim().lowercase().replace(" ", "=").replace("_", "=").take(20) + "]"

fun main() {
    println(listOf<Any>(::path, ::label, ::title, Strings.slug("a"), "a".tag(), Parser.clean("a")))
}
