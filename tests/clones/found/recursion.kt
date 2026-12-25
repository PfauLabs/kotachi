package found.recursion

class Part(val kind: String, val parts: Map<String, Part>)

// Both blocks call `namesOf`, as a function for them can too.
fun namesOf(part: Part, into: MutableList<String>): Int {
    if (part.kind == "array") {
        val inner = part.parts["items"] ?: error("no items in ${part.kind}")
        if (inner.parts.isNotEmpty()) into += inner.parts.keys.map { it.trim().lowercase() }
        println(namesOf(inner, into) + into.size)
    }
    if (part.kind == "map") {
        val inner = part.parts["values"] ?: error("no values in ${part.kind}")
        if (inner.parts.isNotEmpty()) into += inner.parts.keys.map { it.trim().lowercase() }
        println(namesOf(inner, into) + into.size)
    }
    return into.size
}

fun main() {
    println(namesOf(Part("map", emptyMap()), ArrayList()))
}
