package found.labels

data class Label(val text: String, val size: Int, val color: Long, val width: Int, val start: Int, val end: Int)

fun Label.show() {
    println(this)
}

// Little happens here, and still nobody writes it twice by chance.
fun header(text: String) {
    Label(text = text, size = 14, color = 0xff00aa, width = Int.MAX_VALUE, start = 16, end = 4)
        .copy(size = 12, color = 0x00ffaa, width = 320, start = 8, end = 2).copy(width = 1, start = 3, end = 5).show()
}

class Screen {
    fun title(name: String) {
        Label(text = name, size = 14, color = 0xff00aa, width = Int.MAX_VALUE, start = 16, end = 4)
            .copy(size = 12, color = 0x00ffaa, width = 320, start = 8, end = 2).copy(width = 1, start = 3, end = 5).show()
    }
}

class JsonWriter {
    fun write(value: Any?): String = when (value) {
        is Map<*, *> -> value.entries.joinToString(",", "{", "}") { (key, item) -> "$key:" + write(item) }
        is List<*> -> value.joinToString(",", "[", "]") { write(it) }
        else -> "$value"
    }
}

// Calls itself on its own class.
class ReportWriter {
    fun write(value: Any?): String = when (value) {
        is Map<*, *> -> value.entries.joinToString(",", "{", "}") { (key, item) -> "$key:" + write(item) }
        is List<*> -> value.joinToString(",", "[", "]") { write(it) }
        else -> "$value"
    }
}

fun main() {
    println(listOf<Any>(::header, Screen::title, JsonWriter::write, ReportWriter::write))
}
