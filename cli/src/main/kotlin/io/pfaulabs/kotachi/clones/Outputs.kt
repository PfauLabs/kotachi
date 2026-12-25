package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.TreeSet

/** What a function for a block gives at most. */
private const val MAX_OUTPUTS = 3

/** The locals that the statements bind or change and the code around them uses. */
internal fun outputs(place: Place): Set<Int> {
    val range = place.first.index..<place.end
    val isInside = { local: Int -> place.tree.isBoundIn(local, range) }
    val changed = place.nodes.mapNotNull { it.assigned }.filterNot(isInside)
    val used = place.after.filter { it.kind == CodeKind.LOCAL }.mapNotNull { it.local }.filter(isInside)
    return (changed + used).toCollection(TreeSet())
}

/** Neither needs more than a few things of the statements, nor one of them their value and the other a local. */
internal fun givesOne(a: Place, b: Place): Boolean {
    val outputs = listOf(a, b).map { outputs(it).size }
    val isValue = givesValue(a) || givesValue(b)
    return outputs.all { it <= if (isValue) 0 else MAX_OUTPUTS }
}

/** What either place needs of the statements, by the name in the first; null when no function can give it. */
internal fun commonOutputs(a: Place, b: Place, shared: Shared): List<String>? {
    val [outputsA, outputsB] = listOf(outputs(a), outputs(b))
    val pairs = shared.inputs.toMap() + shared.bound
    val onlyInB = outputsB - outputsA.mapNotNull { pairs[it] }.toSet()
    val names = outputsA.map { a.tree.localName(it) } + onlyInB.map { b.tree.localName(it) }
    // Of a variable of the code around it, one function can give the next value, and no more than that.
    val isChanged = listOf(a, b).any { place -> place.nodes.mapNotNull { it.assigned }.any { it in outputs(place) } }
    val isOne = names.size == 1 || (names.size <= MAX_OUTPUTS && !isChanged)
    return names.takeIf { isOne }
}

/** What it takes to give values back. */
internal fun costOf(outputs: List<String>): Int = outputs.size * 2
