package found.protected

abstract class Column(private val collation: String) {
    protected fun quoted(name: String): String = "\"$name\""

    abstract fun sqlType(name: String): String

    protected fun tail(): String = collation
}

class CharColumn(private val width: Int) : Column("C") {
    // A function at file level cannot call `quoted`: the place is `Column`.
    override fun sqlType(name: String): String = buildString {
        append("CHAR($width)")
        if (name.isNotBlank()) append(" COLLATE ").append(quoted(name.trim().lowercase())).append(tail().uppercase().padEnd(8))
    }
}

class TextColumn : Column("T") {
    override fun sqlType(name: String): String = buildString {
        append("TEXT")
        if (name.isNotBlank()) append(" COLLATE ").append(quoted(name.trim().lowercase())).append(tail().uppercase().padEnd(8))
    }
}

fun main() {
    println(listOf(CharColumn(3), TextColumn()).map { it.sqlType("a") })
}
