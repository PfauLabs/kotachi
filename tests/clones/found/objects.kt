package found.objects

import found.objects.Names.isKnown

object Names {
    fun String.isKnown(all: Set<String>): Boolean = trim().lowercase() in all

    fun find(texts: List<String>, all: Set<String>): String? {
        val known = texts.filter { it.isNotBlank() }.firstOrNull { it.isKnown(all) }
        return known?.trim()?.lowercase()?.removePrefix("a-")
    }
}

// Calls the same `isKnown`, which it has to import.
object Titles {
    fun search(texts: List<String>, all: Set<String>): String? {
        val known = texts.filter { it.isNotBlank() }.firstOrNull { it.isKnown(all) }
        return known?.trim()?.lowercase()?.removePrefix("b-")
    }
}

fun main() {
    println(listOf(Names.find(listOf("a"), setOf("a")), Titles.search(listOf("a"), setOf("a"))))
}
