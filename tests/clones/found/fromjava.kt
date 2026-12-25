package found.fromjava

private fun longest(names: List<String>): String {
    val known = names.map { it.trim() }.filter { it.isNotEmpty() }
    return known.maxByOrNull { it.length }.orEmpty().uppercase()
}

// `Files.readAllLines` gives a Java list.
fun ofFile(path: java.nio.file.Path): Int {
    val lines = java.nio.file.Files.readAllLines(path)
    println(path)
    val known = lines.map { it.trim() }.filter { it.isNotEmpty() }
    val name = known.maxByOrNull { it.length }.orEmpty().uppercase()
    return name.length
}

fun main() {
    println(listOf<Any?>(longest(listOf("a")), ::ofFile))
}
