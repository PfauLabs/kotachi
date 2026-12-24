package found.inherited

interface Factory {
    fun probe(name: String): Boolean = name.isNotEmpty()

    fun create(name: String): String
}

// `probe` is a member of `Factory`: so is the shared function.
class First : Factory {
    override fun create(name: String): String {
        val key = name.trim().lowercase().removePrefix("x-").replace(" ", "-")
        return if (probe(key)) "first:" + key.padStart(12) else error("no name")
    }
}

class Second : Factory {
    override fun create(name: String): String {
        val key = name.trim().lowercase().removePrefix("x-").replace(" ", "-")
        return if (probe(key)) "second:" + key.padStart(12) else error("no name")
    }
}

fun main() {
    println(listOf(First(), Second()).map { it.create("a") })
}
