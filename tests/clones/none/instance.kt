package none.instance

class Generator {
    private fun simple(name: String): String =
        name.trim().lowercase().replace(" ", "-").replace("_", "-").padStart(12).take(40)

    fun show(name: String): String = simple(name)

    companion object {
        // Has no instance to call `simple` on.
        fun file(name: String): String =
            "/" + name.trim().lowercase().replace(" ", "-").replace("_", "-").padStart(12).take(40) + ".kt"
    }
}

fun main() {
    println(listOf<Any>(Generator().show("a"), Generator.file("a")))
}
