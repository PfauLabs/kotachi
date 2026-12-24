package found.operators

object Before {
    operator fun String.invoke(n: Int): String = "$this:$n"

    fun show(s: String, n: Int): String =
        s(n).trim().lowercase().padStart(8) + ":" + s(n + 1).uppercase().padEnd(8)
}

object After {
    operator fun String.invoke(n: Int): String = "$n:$this"

    // The other operator is a difference.
    fun show(s: String, n: Int): String =
        s(n).trim().lowercase().padStart(8) + ":" + s(n + 1).uppercase().padEnd(8)
}

fun main() {
    println(listOf<Any>(Before.show("a", 1), After.show("a", 1)))
}
