package io.pfaulabs.kotachi.clones

private val WORD = Regex("""[\w$.:]*[\w$]\??|\W""")

/** The words in which the types or keys differ, each pair once, or the part that is built differently. */
internal fun differingParts(a: String, b: String): List<Pair<String, String>> {
    val [wordsA, wordsB] = listOf(a, b).map { text -> WORD.findAll(text).map { it.value }.toList() }
    val differing = wordsA.zip(wordsB).filter { [x, y] -> x != y }.distinct()
    val isAlike = wordsA.size == wordsB.size && differing.all { [x, y] -> isName(x) && isName(y) }
    return if (isAlike) differing else listOf(withoutSameEnds(wordsA, wordsB) ?: (a to b))
}

private fun isName(word: String): Boolean = word.last().let { it.isLetterOrDigit() || it in "?_$" }

/** `A` and `List<B>` for `Set<A>` and `Set<List<B>>`; null when what is left is no type of its own. */
private fun withoutSameEnds(a: List<String>, b: List<String>): Pair<String, String>? {
    val start = a.zip(b).takeWhile { [x, y] -> x == y }.size
    val [restA, restB] = listOf(a.drop(start), b.drop(start))
    val end = restA.asReversed().zip(restB.asReversed()).takeWhile { [x, y] -> x == y }.size
    // `>` at the end may belong to a word before it.
    return (end downTo 0).firstNotNullOfOrNull { same ->
        val parts = listOf(restA.dropLast(same), restB.dropLast(same))
        parts.takeIf { all -> all.all { isBalanced(it) } }?.map { it.joinToString("") }?.let { [x, y] -> x to y }
    }
}

private fun isBalanced(words: List<String>): Boolean = words.isNotEmpty() && isName(words.first()) &&
    words.count { it == "<" } == words.count { it == ">" } && words.count { it == "(" } == words.count { it == ")" }

/** `A` and `B` for the keys of `A.load` and `B.load` or the types: one class in the place of another. */
internal fun renamedClass(x: String, y: String): Pair<String, String>? =
    differingParts(x, y).map { [a, b] -> classesIn(a, b) }.distinct().singleOrNull()

private fun classesIn(a: String, b: String): Pair<String, String>? {
    val [pathA, pathB] = listOf(a, b).map { it.removeSuffix("?").split('.') }
    val after = pathA.asReversed().zip(pathB.asReversed()).takeWhile { [x, y] -> x == y }.size
    val [classA, classB] = listOf(pathA, pathB).map { classAt(it, it.lastIndex - after) }
    return if (classA == null || classB == null) null else classA to classB
}

/** The class that the word at [index] names, or whose package it belongs to. */
private fun classAt(path: List<String>, index: Int): String? =
    (maxOf(index, 0)..path.lastIndex).firstOrNull { path[it].firstOrNull()?.isUpperCase() == true }
        ?.let { path.take(it + 1).joinToString(".") }

/** The one class that [x] has another for in [y], when they are the same code otherwise. */
internal fun renamedClass(x: Node, y: Node): Pair<String, String>? {
    val [nodesX, nodesY] = listOf(x, y).map { it.within }
    val isAlike = nodesX.size == nodesY.size &&
        nodesX.zip(nodesY).all { [a, b] -> a.kind == b.kind && a.kids.size == b.kids.size }
    val differing = if (isAlike) nodesX.zip(nodesY).filter { [a, b] -> a.label != b.label } else emptyList()
    return differing.map { [a, b] -> renamedClass(a.name, b.name) }.distinct().singleOrNull()
}
