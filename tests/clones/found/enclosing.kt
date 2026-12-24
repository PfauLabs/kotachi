package found.enclosing

class Outer(private val prefix: String) {
    fun format(a: String, b: String): String {
        val p = prefix.trim().lowercase()
        return "$p:${a.trim()}:${b.trim()}".uppercase()
    }

    // Can call `format` where it is.
    inner class Inner {
        fun copy(a: String, b: String): String {
            val p = prefix.trim().lowercase()
            return "$p:${a.trim()}:${b.trim()}".uppercase()
        }
    }
}

// Others may call `Parser.parse`: it stays and calls this one.
private fun parse(s: String): Int = s.trim().lowercase().removePrefix("0x").toInt(16).coerceIn(0, 255)

class Parser {
    fun parse(s: String): Int = s.trim().lowercase().removePrefix("0x").toInt(16).coerceIn(0, 255)
}

fun main() {
    println(listOf<Any>(Outer("a").format("b", "c"), Outer("a").Inner().copy("b", "c"), parse("1"), Parser().parse("1")))
}
