package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.TreeMap
import java.util.TreeSet

/** Statements smaller than this do not start a run. */
private const val MIN_SEED = 4

/** Too few expressions, or too little that does something, for a function of its own. */
private const val MIN_SIZE = 18
private const val MIN_LOGIC = 7

/** The expressions that a block has to share for each point of cost. */
private const val PER_COST = 5
private const val TRIES = 40

/** The same statements in two functions. */
internal class Run(
    val a: Place,
    val b: Place,
    val shared: Shared,
    /** The local that the statements give to the code after them. */
    val output: String?,
) {
    /** The value of the statements is what the function returns. */
    val givesResult: Boolean get() = output == null &&
        a.nodes.any { it.kind == CodeKind.RETURN && it.kids.isNotEmpty() }
}

/** The same statements in several functions. */
internal class Cluster(val best: Run, val others: List<Run>, val differences: List<Difference>) {
    val places: List<Place> get() = listOf(best.a, best.b) + others.map { it.b }
}

/** The blocks that the functions of [pairs] share; [canShare] tells whether one function can serve all of a list. */
internal fun findBlocks(pairs: List<Pair<Tree, Tree>>, canShare: (List<Tree>) -> Boolean): List<Cluster> {
    val runs = pairs.flatMap { [a, b] -> runs(a, b) }.sortedByDescending { it.shared.size }
    val clusters = ArrayList<Cluster>()
    val taken = ArrayList<Place>()
    for (run in runs) {
        // The larger runs came first: this one is a part of one, or another pair of its copies.
        if (listOf(run.a, run.b).any { place -> taken.any { it.isSame(place) || it.holds(place) } }) {
            continue
        }

        val cluster = settle(run, runs, canShare)
        clusters += cluster
        taken += cluster.places
    }

    // The functions name a finding: their largest block stands for the others they share.
    return clusters.distinctBy { cluster -> cluster.places.map { it.tree.decl.key }.toSortedSet().joinToString() }
}

/** [best] with the other places that one function with the same parameters serves. */
private fun settle(best: Run, runs: List<Run>, canShare: (List<Tree>) -> Boolean): Cluster {
    val others = ArrayList<Run>()
    var differences = best.shared.differences
    val places = arrayListOf(best.a, best.b)
    val linked = runs.filter { run -> listOf(run.a, run.b).any { it.isSame(best.a) || it.isSame(best.b) } }
        .flatMap { listOf(it.a, it.b) }
    for (place in linked) {
        if (places.any { it.isSame(place) } || !canShare((places + place).map { it.tree }.distinct())) {
            continue
        }

        val run = runs(best.a.tree, place.tree).firstOrNull { it.a == best.a && it.b.isSame(place) } ?: continue
        val all = differences.with(run.shared.differences)
        val isWorthIt = listOf(run, best).all { isWorthIt(it.shared, all, it.output) }
        if (isWorthIt && canHold((places + place).map { it.tree }.distinct(), all)) {
            differences = all
            others += run
            places += run.b
        }
    }

    return Cluster(best, others.sortedWith(compareBy({ it.b.tree }, { it.b.first.index })), differences)
}

/** The runs of statements that one function could hold for both, largest first. */
private fun runs(a: Tree, b: Tree): List<Run> {
    val listsOfB = TreeMap<Long, ArrayList<List<Node>>>()
    for (list in statementLists(b)) {
        seeds(list).forEach { listsOfB.getOrPut(it) { ArrayList() } += list }
    }

    return statementLists(a).flatMap { list ->
        seeds(list).flatMap { listsOfB[it].orEmpty() }.distinctBy { it.first().index }.sortedBy { it.first().index }
            .flatMap { other -> sharedRuns(list, other) }
    }.sortedByDescending { it.shared.size }
}

internal fun statementLists(tree: Tree): List<List<Node>> =
    (listOf(tree.statements) + tree.nodes.filter { it.kind == CodeKind.BLOCK }.map { it.kids })
        .filter { it.isNotEmpty() }

private fun seeds(statements: List<Node>): Set<Long> =
    statements.filter { it.size >= MIN_SEED }.mapTo(TreeSet()) { it.sketch }

private fun sharedRuns(itemsA: List<Node>, itemsB: List<Node>): List<Run> {
    val stretches = ArrayList<ArrayList<Aligned>>()
    for (pair in Unifier(itemsA.first().tree, itemsB.first().tree).alignment.align(itemsA, itemsB)) {
        val last = stretches.lastOrNull()?.last()
        if (last != null && pair.atA == last.atA + 1 && pair.atB == last.atB + 1) {
            stretches.last() += pair
        } else {
            stretches += arrayListOf(pair)
        }
    }

    return stretches.mapNotNull { stretch ->
        parts(stretch).mapNotNull { judge(it) }.maxByOrNull { it.shared.size - PER_COST * it.shared.cost }
    }
}

/** The stretch and its parts, largest first: one statement too many can keep the others from being a function. */
private fun parts(stretch: List<Aligned>): List<List<Aligned>> = (stretch.size downTo 1).asSequence()
    .flatMap { length -> (0..stretch.size - length).asSequence().map { stretch.subList(it, it + length) } }
    .take(TRIES)
    .filter { part -> part.sumOf { it.a.size } >= MIN_SIZE }
    .toList()

private fun judge(part: List<Aligned>): Run? {
    val a = Place(part.first().a, part.last().a)
    val b = Place(part.first().b, part.last().b)
    if (!canBeFunction(a, b)) {
        return null
    }

    val unifier = Unifier(a.tree, b.tree)
    part.forEach { (val first = a, val second = b) -> unifier.unify(first, second) }
    val shared = unifier.shared
    val outputA = outputs(a).singleOrNull()
    val outputB = outputs(b).singleOrNull()
    val pairs = shared.inputs.toMap() + shared.bound
    val isSameOutput = outputA == null || outputB == null || pairs[outputA] == outputB
    val name = outputA?.let { a.tree.localName(it) } ?: outputB?.let { b.tree.localName(it) }
    val isSame = isSameOutput && !isMirrored(a.tree, b.tree, shared)
    val isGood = isSame && isWorthIt(shared, shared.differences, name) &&
        canHold(listOf(a.tree, b.tree), shared.differences)
    return Run(a, b, shared, name).takeIf { isGood }
}

private fun canBeFunction(a: Place, b: Place): Boolean {
    // All of both functions: they are a family or nothing.
    val isWhole = listOf(a, b).all { it.statements == it.tree.statements }
    val isMovable = canMove(a, b) && canMove(b, a) && givesOne(a, b)
    return !isWhole && isMovable && !listsFields(a)
}

/** Neither needs more than one thing of the statements, nor one of them their value and the other a local. */
private fun givesOne(a: Place, b: Place): Boolean {
    val outputs = listOf(a, b).map { outputs(it).size }
    val isValue = givesValue(a) || givesValue(b)
    return outputs.all { it <= if (isValue) 0 else 1 }
}

/** What moves away has to be worth a function, and at each place a call with what goes in and out. */
private fun isWorthIt(shared: Shared, differences: List<Difference>, output: String?): Boolean {
    val passed = shared.inputs.size + if (output == null) 0 else 2
    return shared.size >= MIN_SIZE && shared.logic >= MIN_LOGIC &&
        shared.inputs.size + differences.params.size <= MAX_PARAMS &&
        shared.size >= (differences.totalCost() + passed) * PER_COST
}
