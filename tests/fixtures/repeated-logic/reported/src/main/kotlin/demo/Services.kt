package demo

annotation class Service

abstract class Mailer

abstract class Pager

// Reported: `allopen` opens the classes, and still nothing can override a private `prefix`.
@Service
class Mails(private val prefix: String) : Mailer() {
    fun send(names: List<String>): Int {
        val known = names.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (known.isEmpty()) return 0
        for (name in known) println(prefix + name.lowercase().padStart(12))
        return known.sumOf { it.length }
    }
}

@Service
class Pages(private val prefix: String) : Pager() {
    fun send(names: List<String>): Int {
        val known = names.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (known.isEmpty()) return 0
        for (name in known) println(prefix + name.lowercase().padStart(12))
        return known.sumOf { it.length }
    }
}
