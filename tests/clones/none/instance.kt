package none.instance

class Generator {
    private fun simple(name: String): String =
        name.reversed().uppercase().replace("/", ".").removeSuffix(".").padEnd(9).drop(1)

    fun show(name: String): String = simple(name)

    companion object {
        // Has no instance to call `simple` on.
        fun file(name: String): String =
            "/" + name.reversed().uppercase().replace("/", ".").removeSuffix(".").padEnd(9).drop(1) + ".kt"
    }
}

fun main() {
    println(listOf<Any>(Generator().show("a"), Generator.file("a")))
}
