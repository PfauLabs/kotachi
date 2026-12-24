package demo.lib

// Public API of a library published to an Ivy repository: callers live in other builds.
fun parse(text: String): List<String> = text.split(',')

// Internal and unused: no other build can call it.
internal fun unusedInternal(): Int = 42
