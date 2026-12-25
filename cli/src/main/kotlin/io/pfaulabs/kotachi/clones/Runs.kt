package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.TreeMap
import java.util.TreeSet

/** Statements smaller than this do not start a run. */
private const val MIN_SEED = 4

/** Too few expressions, or too little that does something, for a function of its own. */
private const val MIN_SIZE = 14
private const val MIN_LOGIC = 5

/** The expressions that a block has to share for each point of cost. */
private const val PER_COST = 4
private const val TRIES = 40

/** Statements that a copy can have between two that both have. */
private const val MAX_GAP = 2
private val VALUES =
    setOf(CodeKind.CALL, CodeKind.NEW, CodeKind.IF, CodeKind.WHEN, CodeKind.LAZY, CodeKind.OPERATOR, CodeKind.OTHER)

/** The same statements in two functions. */
internal class Run(
    val a: Place,
    val b: Place,
    val shared: Shared,
    /** The local that the statements give to the code after them. */
    val outputs: List<String>,
) {
    /** The value of the statements is what the function returns. */
    val givesResult: Boolean get() = outputs.isEmpty() && !isGuard(a) &&
        a.nodes.any { it.kind == CodeKind.RETURN && it.kids.isNotEmpty() }
}

/** The runs of statements that one function could hold for both, largest first. */
internal fun runs(a: Tree, b: Tree): List<Run> =
    (if (a === b) runsIn(a) else runsBetween(a, b)).sortedByDescending { it.shared.size }

/** Statements that one function has twice. */
private fun runsIn(tree: Tree): List<Run> {
    val lists = (statementLists(tree) + largeValues(tree)).map { it to seeds(it) }
    val inTwo = lists.flatMapIndexed { index, [list, seeds] ->
        lists.drop(index + 1).filter { [_, others] -> others.any { it in seeds } }
            .flatMap { [other, _] -> sharedRuns(list, other) }
    }
    val inOne = lists.flatMap { [list, _] ->
        val starts = list.indices.filter { at ->
            list[at].size >= MIN_SEED && list.subList(0, at).any { it.sketch == list[at].sketch }
        }
        starts.take(TRIES).flatMap { sharedRuns(list.subList(0, it), list.subList(it, list.size)) }
    }
    return inTwo + inOne
}

private fun runsBetween(a: Tree, b: Tree): List<Run> {
    val listsOfB = TreeMap<Long, ArrayList<List<Node>>>()
    for (list in statementLists(b) + largeValues(b)) {
        seeds(list).forEach { listsOfB.getOrPut(it) { ArrayList() } += list }
    }

    return (statementLists(a) + largeValues(a)).flatMap { list ->
        seeds(list).flatMap { listsOfB[it].orEmpty() }.distinctBy { it.first().index }.sortedBy { it.first().index }
            .flatMap { other -> sharedRuns(list, other) }
    }
}

internal fun statementLists(tree: Tree): List<List<Node>> =
    (listOf(tree.statements) + tree.nodes.filter { it.kind == CodeKind.BLOCK }.map { it.kids })
        .filter { it.isNotEmpty() }

/** Expressions that could be a function by themselves and are no statement. */
private fun largeValues(tree: Tree): List<List<Node>> = tree.nodes
    .filter { it.size >= MIN_SIZE && it.kind in VALUES && it.parent?.kind != CodeKind.BLOCK && it.parent != tree.root }
    .map { listOf(it) }

private fun seeds(statements: List<Node>): Set<Long> =
    statements.filter { it.size >= MIN_SEED }.mapTo(TreeSet()) { it.sketch }

private fun sharedRuns(itemsA: List<Node>, itemsB: List<Node>): List<Run> {
    val stretches = ArrayList<ArrayList<Aligned>>()
    for (pair in Unifier(itemsA.first().tree, itemsB.first().tree).alignment.align(itemsA, itemsB)) {
        val last = stretches.lastOrNull()?.last()
        val isNext = last != null && maxOf(pair.atA - last.atA, pair.atB - last.atB) <= MAX_GAP + 1
        if (isNext) {
            stretches.last() += pair
        } else {
            stretches += arrayListOf(pair)
        }
    }

    return stretches.mapNotNull { stretch ->
        parts(stretch).mapNotNull { judge(it) }.maxByOrNull { it.shared.saved }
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

    val unifier = Unifier(a.tree, b.tree, areGuards = isGuard(a))
    unifier.unifyLists(a.statements, b.statements)
    val shared = unifier.shared
    val outputs = commonOutputs(a, b, shared)
    val isSame = outputs != null && !isMirrored(a.tree, b.tree, shared)
    val isGood = isSame && isWorthIt(shared, shared.differences, outputs) &&
        canHold(listOf(a.tree, b.tree), shared.differences)
    return if (isGood) Run(a, b, shared, outputs) else null
}

private fun canBeFunction(a: Place, b: Place): Boolean {
    // All of both functions: they are a family or nothing.
    val isWhole = listOf(a, b).all { it.isWhole }
    val isMovable = canMove(a, b) && canMove(b, a) && givesOne(a, b)
    val isApart = a.tree !== b.tree || a.end <= b.first.index || b.end <= a.first.index
    return !isWhole && isApart && isMovable && !listsFields(a)
}

/** What moves away has to be worth a function, and at each place a call with what goes in and out. */
internal fun isWorthIt(shared: Shared, differences: List<Difference>, outputs: List<String>): Boolean {
    val passed = shared.inputs.size + costOf(outputs)
    return shared.size >= MIN_SIZE && shared.logic >= MIN_LOGIC &&
        shared.inputs.size + differences.params.size <= MAX_PARAMS &&
        shared.size >= (differences.totalCost() + passed) * PER_COST
}
