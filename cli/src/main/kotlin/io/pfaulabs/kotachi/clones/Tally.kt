package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.TreeMap

/** The expressions that a parameter more has to bring. */
private const val PER_DIFFERENCE = 4

/** What two pieces of code share so far, and where they differ. */
internal class Tally(private val differ: Differ) {
    var size = 0
        private set
    var logic = 0
        private set
    val differences = ArrayList<Difference>()

    /** Uses of locals from outside the compared code, by the two that stand for one another. */
    private val inputs = LinkedHashMap<Pair<Int, Int>, List<Pair<Node, Node>>>()

    fun add(more: List<Difference>) {
        differences += more
    }

    fun addInput(x: Node, y: Node) {
        inputs.merge((x.local ?: 0) to (y.local ?: 0), listOf(x to y)) { known, next -> known + next }
    }

    fun count(node: Node) {
        size += node.ownSize
        logic += node.ownLogic
    }

    /** What it is worth to have this in the shared function, with its differences as parameters. */
    fun gain(): Int = size -
        PER_DIFFERENCE *
        withoutInlined(withoutRenamed(differences.distinctBy { it.meaning })).params.sumOf { it.cost }

    operator fun plusAssign(other: Tally) {
        size += other.size
        logic += other.logic
        differences += other.differences
        other.inputs.values.flatten().forEach { [x, y] -> addInput(x, y) }
    }

    /** The differences as parameters: one for each thing, however often it differs. */
    fun toShared(): Shared {
        // The first use tells which input stands for which; another pair of them is one more value to pass.
        val paired = LinkedHashSet<Pair<Int, Int>>()
        val crossed = inputs.filterKeys { [x, y] ->
            val isFree = paired.none { [otherX, otherY] -> otherX == x || otherY == y }
            if (isFree) {
                paired += x to y
            }

            !isFree
        }
        crossed.values.flatten().forEach { [x, y] -> differences += differ.whole(x, y) }
        val differences = TreeMap<String, Difference>()
        this.differences.forEach { differences.merge(it.meaning, it, Difference::merged) }

        val ordered =
            withoutNarrowed(differences.values).sortedWith(
                compareBy({ (val a, val b) -> (a ?: b)?.index ?: -1 }, { it.meaning }),
            )
        return Shared(size, logic, withoutInlined(withoutRenamed(ordered)), paired, differ.locals.bound)
    }
}

/** What a property gives after a check is no parameter besides its value: the shared code has the check too. */
private fun withoutNarrowed(differences: Collection<Difference>): List<Difference> {
    val uses = differences.filter { (val need, val a) -> need == Need.FUNCTION && a?.kind == CodeKind.READ }
        .groupBy(::textsOf)
    val values = differences.filter { it.need == Need.VALUE }.map(::textsOf).filter { it in uses }
    return differences.mapNotNull { difference ->
        val texts = textsOf(difference)
        when {
            texts !in values -> difference
            difference.need != Need.VALUE -> null
            else -> difference.copy(sites = difference.sites + uses.getValue(texts).flatMap { it.sites })
        }
    }
}

private fun textsOf(difference: Difference): Pair<String, String> = difference.textA to difference.textB

/** Another class in the place of one is one thing to pass, however many of its members the code uses. */
private fun withoutRenamed(differences: List<Difference>): List<Difference> {
    val known = differences.filter { it.need == Need.TYPE }.mapNotNullTo(LinkedHashSet()) { it.renamed }
    return differences.map { difference ->
        val isKnown = difference.need == Need.FUNCTION && difference.renamed?.let { !known.add(it) } == true
        if (isKnown) difference.copy(isImplied = true) else difference
    }
}

/** `val x = a()` that only one copy has is no step when all its uses are in one part that the copies pass anyway. */
private fun withoutInlined(differences: List<Difference>): List<Difference> {
    val named = differences.filter { it.inlined.isNotEmpty() }
    val passed = differences.filter { it.need == Need.FUNCTION || it.need == Need.VALUE }
    val inlined = named.mapNotNull { gap -> passed.firstOrNull { it.holdsUses(gap) }?.let { gap to it } }
    // The value under the name is what the other copy has in that place.
    val same = inlined.filter { [gap, difference] -> isNamed(gap, difference) }.map { it.second }
    val dropped = inlined.mapTo(LinkedHashSet()) { it.first }.apply { addAll(same) }
    return differences.filter { it !in dropped }
}

private fun Difference.holdsUses(gap: Difference): Boolean {
    val statement = gap.a ?: gap.b ?: return false
    val code = (if (gap.a != null) a else b) ?: return false
    return statement.tree.nodes.filter { it.kind == CodeKind.LOCAL && it.local in gap.inlined }
        .all { it.index in code.range }
}

private fun isNamed(gap: Difference, difference: Difference): Boolean {
    val [name, value] = if (gap.a != null) difference.a to difference.b else difference.b to difference.a
    return name?.kind == CodeKind.LOCAL && (gap.a ?: gap.b)?.kids?.first()?.outline == value?.outline
}
