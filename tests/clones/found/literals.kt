package found.literals

class Reader {
    fun mark(text: String): String {
        val name = Reader::class.simpleName.orEmpty().lowercase()
        if (text.isBlank()) return name
        return "$name:${text.trim().uppercase()}:${text.length}"
    }
}

class Writer {
    // Another class is another name.
    fun mark(text: String): String {
        val name = Writer::class.simpleName.orEmpty().lowercase()
        if (text.isBlank()) return name
        return "$name:${text.trim().uppercase()}:${text.length}"
    }
}

fun main() {
    println(listOf<Any?>(Reader().mark("a"), Writer().mark("a")))
}
