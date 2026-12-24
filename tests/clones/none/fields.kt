package none.fields

class Entry(val key: String, val role: String, val isRequired: Boolean)

class Seat(val key: String, val role: String, val isRequired: Boolean)

fun entries(all: List<Entry>, isFull: Boolean): List<Map<String, String>> = all.map { entry ->
    buildMap {
        put("key", entry.key.trim().lowercase())
        put("role", entry.role.trim().lowercase())
        put("required", entry.isRequired.toString().trim().lowercase())
        if (isFull) put("full", "yes")
    }
}

// Three fields that both answers have, and nothing that the project decides.
fun seats(all: List<Seat>): List<Map<String, String>> {
    println(all.size)
    return all.filter { it.key != "none" }.map { seat ->
        buildMap {
            put("kind", "seat")
            put("key", seat.key.trim().lowercase())
            put("role", seat.role.trim().lowercase())
            put("required", seat.isRequired.toString().trim().lowercase())
        }
    }
}

class Problem(val title: String, val details: Map<String, String>, val code: Int)

// `Problem` is what the two share.
fun tooLarge(size: Int, limit: Int): Problem =
    Problem("the text is $size bytes, over the $limit limit", mapOf("size" to "$size", "limit" to "$limit"), 413)

fun tooLong(size: Int, limit: Int): Problem =
    Problem("the name has $size letters of $limit", mapOf("size" to "$size", "limit" to "$limit"), 413)

fun main() {
    println(listOf<Any>(::entries, ::seats, ::tooLarge, ::tooLong))
}
