package io.pfaulabs.kotachi.clones

/** A value of [type] can go where a function takes [wanted], which may have type parameters of it: `List<$0>?`. */
internal fun isPassedAs(type: String?, wanted: String?, given: MutableMap<String, String>): Boolean {
    val [own, declared] = fromJava(type, wanted)
    return own == declared || declared == null ||
        (own != null && isInstance(own, declared.removeSuffix("?"), given))
}

/** What a function gives as [result] can be used where the code has a value of [type]. */
internal fun isResultOf(result: String?, type: String?, given: MutableMap<String, String>): Boolean =
    result == type || result == null ||
        (
            type != null && (!result.endsWith("?") || type.endsWith("?")) &&
                isPassedAs(type.removeSuffix("?"), result, given)
            )

/** [type] is [pattern] with a type for each `$0` in it, the same as before when [given] has one. */
private fun isInstance(type: String, pattern: String, given: MutableMap<String, String>): Boolean {
    var at = 0
    var next = 0
    while (next < pattern.length) {
        val parameter = Regex("""\$\d+""").matchAt(pattern, next)?.value
        if (parameter == null) {
            if (type.getOrNull(at) != pattern[next]) {
                return false
            }

            at++
            next++
        } else {
            next += parameter.length
            val end = endOfType(type, at)
            val part = type.substring(at, end).let { if (pattern.getOrNull(next) == '?') it.removeSuffix("?") else it }
            if (part.isEmpty() || (given.putIfAbsent(parameter, part) ?: part) != part) {
                return false
            }

            at += part.length
        }
    }

    return at == type.length
}

private val TYPE_PART = Regex("""->|[<>(),]| ->""")

/** Where the type that starts at [start] ends: at the next `, `, `>` or `)` that is not in it, or at an arrow. */
private fun endOfType(type: String, start: Int): Int {
    var depth = 0
    for (part in TYPE_PART.findAll(type, start)) {
        val isEnd = depth == 0 && part.value !in OPENING && (type[start] != '(' || part.value !in ARROWS)
        if (isEnd) {
            return part.range.first
        }

        depth += when (part.value) {
            in OPENING -> 1
            ">", ")" -> -1
            else -> 0
        }
    }

    return type.length
}

private val OPENING = setOf("<", "(")
private val ARROWS = setOf("->", " ->")

/** A `(Mutable)List` that Java gives is the `List` or the `MutableList` of the other copy. */
internal fun fromJava(x: String?, y: String?): Pair<String?, String?> {
    if (x == null || y == null || (JAVA_COLLECTION in x) == (JAVA_COLLECTION in y)) {
        return x to y
    }

    val kind = if ("Mutable" in x.replace(JAVA_COLLECTION, "") + y.replace(JAVA_COLLECTION, "")) "Mutable" else ""
    return x.replace(JAVA_COLLECTION, kind) to y.replace(JAVA_COLLECTION, kind)
}

private const val JAVA_COLLECTION = "(Mutable)"
