package found.pairs

// Two functions of the same two classes are one finding: they need one class to extend.
class Mails(private val sender: String) {
    private val queue = ArrayList<String>()

    fun add(texts: List<String>): Int {
        queue += texts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",") { it.lowercase() }
        println(sender + ": " + queue.size)
        return queue.size * 2
    }

    fun next(limit: Int): String {
        val text = queue.firstOrNull() ?: return "no mail"
        queue.removeAt(0)
        if (limit > text.length) return text.trim() + sender
        return sender.uppercase().padStart(10) + ":" + text.take(limit).reversed()
    }
}

class Texts(private val sender: String) {
    private val queue = ArrayList<String>()

    fun add(texts: List<String>): Int {
        queue += texts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",") { it.lowercase() }
        println(sender + ": " + queue.size)
        return queue.size * 2
    }

    fun next(limit: Int): String {
        val text = queue.firstOrNull() ?: return "no text"
        queue.removeAt(0)
        if (limit > text.length) return text.trim() + sender
        return sender.uppercase().padStart(10) + ":" + text.take(limit).reversed()
    }
}

fun main() {
    println(listOf<Any>(Mails::add, Mails::next, Texts::add, Texts::next))
}
