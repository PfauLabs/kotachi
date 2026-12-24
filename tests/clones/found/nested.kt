package found.nested

class JsonReader {
    private class Entry(val name: String, val size: Int)

    fun describe(names: List<String>): String {
        val entries = names.filter { it.isNotBlank() }.map { Entry(it.trim(), it.length) }
        return entries.sortedBy { it.size }.joinToString(", ") { it.name.lowercase() }
    }
}

class JsonWriter {
    private class Entry(val name: String, val size: Int)

    fun describe(names: List<String>): String {
        val entries = names.filter { it.isNotBlank() }.map { Entry(it.trim(), it.length) }
        return entries.sortedBy { it.size }.joinToString(", ") { it.name.lowercase() }
    }
}

fun main() {
    println(listOf<Any>(JsonReader::describe, JsonWriter::describe))
}
