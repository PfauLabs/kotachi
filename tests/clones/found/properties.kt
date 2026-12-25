package found.properties

class Small(private val names: List<String>) {
    val longest: String by lazy {
        val known = names.map { it.trim() }.filter { it.isNotEmpty() }
        if (known.isEmpty()) "none" else known.maxBy { it.length }.uppercase()
    }
}

class Large(private val names: List<String>) {
    val longest: String by lazy {
        val known = names.map { it.trim() }.filter { it.isNotEmpty() }
        if (known.isEmpty()) "none" else known.maxBy { it.length }.uppercase()
    }

    init {
        println(names)
        for (name in names) {
            if (name.isBlank()) continue
            println(name.trim().length * 2 + name.count { it == 'a' })
            println(name.trim().uppercase().padEnd(12))
        }
    }
}

fun show(names: List<String>): Int {
    for (name in names) {
        if (name.isBlank()) continue
        println(name.trim().length * 2 + name.count { it == 'a' })
        println(name.trim().uppercase().padEnd(12))
    }
    return names.size
}

fun main() {
    println(listOf<Any?>(Small(listOf("a")).longest, Large(listOf("a")).longest, show(listOf("a"))))
}
