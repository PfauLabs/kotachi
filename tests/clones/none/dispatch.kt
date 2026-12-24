package none.dispatch

interface Formatter {
    val prefix: String

    fun title(s: String): String =
        (prefix + ":" + s).trim().lowercase().replace(" ", "~").replace("_", "~").padStart(12).take(42)
}

class Custom(override val prefix: String) : Formatter {
    override fun title(s: String): String = "custom:$s"
}

fun render(f: Formatter, s: String): String =
    "[" + (f.prefix + ":" + s).trim().lowercase().replace(" ", "~").replace("_", "~").padStart(12).take(42) + "]"

fun main() {
    println(listOf<Any>(Custom("a").title("b"), render(Custom("a"), "b")))
}
