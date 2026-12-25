package found.operators

object Before {
    operator fun String.invoke(n: Int): String = "$this:$n"

    fun show(s: String, n: Int): String {
        if (n < 0 || s.isBlank()) return s.trim()
        return s(n).trim().lowercase().padStart(n) + s + s(n + 1).uppercase().padEnd(n * 2)
    }
}

object After {
    operator fun String.invoke(n: Int): String = "$n:$this"

    // The other operator is a difference.
    fun show(s: String, n: Int): String {
        if (n < 0 || s.isBlank()) return s.trim()
        return s(n).trim().lowercase().padStart(n) + s + s(n + 1).uppercase().padEnd(n * 2)
    }
}

fun main() {
    println(listOf<Any>(Before.show("a", 1), After.show("a", 1)))
}
