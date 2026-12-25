package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import io.pfaulabs.kotachi.semantic.EXT_PREFIX
import java.util.TreeMap
import java.util.TreeSet

/** Too little code for a function of its own. */
private const val MIN_SHARED = 9
private const val MIN_LOGIC = 4

/** Shorter functions that give a `Boolean` state one fact. */
private const val MIN_CONDITION = 20

/** More parameters than this make the shared function worse than the copies. */
internal const val MAX_PARAMS = 7

/** Expressions that a pair has to share for each point of cost; a larger group saves more and needs fewer. */

private const val PER_COST = 4

/** The part of the larger function that has to be shared, in quarters. */
private const val SHARED_QUARTERS = 3
private const val QUARTERS = 4

/** As many shared expressions are worth a function that takes the rest of the larger copy. */
private const val MIN_LARGE = 20

/** The expressions that go away when the copies become calls. */
private const val MIN_GAIN = 6

/** Functions that one function with parameters can replace. */
internal class Family(
    /** The one that the others are compared with. */
    val center: Tree,
    val others: List<Member>,
    /** What differs in any of them, once each. */
    val differences: List<Difference>,
    /** The fewest expressions that the center shares with another. */
    val shared: Int,
) {
    class Member(val tree: Tree, val differences: List<Difference>)

    val trees: List<Tree> get() = listOf(center) + others.map { it.tree }
}

/** Groups the functions of [pairs]; [canShare] tells whether one function can serve all of a list. */
internal fun findFamilies(pairs: List<Pair<Tree, Tree>>, canShare: (List<Tree>) -> Boolean): List<Family> {
    val near = TreeMap<Tree, TreeSet<Tree>>()
    for ([a, b] in pairs) {
        if (likeness(a, b) != null) {
            near.getOrPut(a) { TreeSet() } += b
            near.getOrPut(b) { TreeSet() } += a
        }
    }

    val left = TreeSet(near.keys)
    val families = ArrayList<Family>()
    while (left.isNotEmpty()) {
        val center = left.maxBy { tree -> near.getValue(tree).count { it in left } }
        val family = gather(center, connected(near, left, center), canShare)
        left -= family?.trees?.toSet() ?: setOf(center)
        family?.let { families += it }
    }

    return families
}

/** The functions that a chain of likenesses links to [center]: long lists of look-alikes compare neighbours only. */
private fun connected(near: Map<Tree, Set<Tree>>, left: Set<Tree>, center: Tree): Set<Tree> {
    val seen = TreeSet<Tree>()
    val queue = ArrayDeque(listOf(center))
    while (queue.isNotEmpty()) {
        near[queue.removeFirst()].orEmpty()
            .filter { it != center && it in left && seen.add(it) }
            .forEach { queue += it }
    }

    return seen
}

private fun gather(center: Tree, others: Set<Tree>, canShare: (List<Tree>) -> Boolean): Family? {
    val inputs = center.params.size
    var differences = emptyList<Difference>()
    var shared = center.root.size
    val members = ArrayList<Family.Member>()
    val likes = others.mapNotNull { other -> likeness(center, other)?.let { other to it } }
        .sortedBy { [_, likeness] -> likeness.cost }
    for ([tree, likeness] in likes) {
        val all = differences.with(likeness.differences)
        val least = minOf(shared, likeness.size)
        val isServed = least >= PER_COST * all.totalCost() && inputs + all.params.size <= MAX_PARAMS
        val trees = buildList {
            add(center)
            members.mapTo(this) { it.tree }
            add(tree)
        }
        if (isServed && canShare(trees) && canHold(trees, all)) {
            differences = all
            shared = least
            members += Family.Member(tree, likeness.differences)
        }
    }

    // What stays of each copy: the call and what it passes.
    val call = 1 + inputs + differences.params.size
    val isWorthIt = members.isNotEmpty() && shared >= PER_COST * differences.totalCost() &&
        members.size * shared >= (members.size + 1) * call + MIN_GAIN
    return Family(center, members, differences, shared).takeIf { isWorthIt }
}

/** What [a] and [b] share when that is most of both and the rest can become parameters. */
private fun likeness(a: Tree, b: Tree): Shared? {
    val isTied = a.owner != b.owner && (a.callsSuper || b.callsSuper)
    if (isTied || a.nodes.usesUnnamed() || b.nodes.usesUnnamed()) {
        return null
    }

    val shared = Unifier(a, b).unifyFunctions()
    // The larger one passes what it does more, when the shared code is much.
    val whole = if (shared.size >= MIN_LARGE) minOf(a.root.size, b.root.size) else maxOf(a.root.size, b.root.size)
    val isMost = shared.size * QUARTERS >= whole * SHARED_QUARTERS
    val isEnough = shared.size >= MIN_SHARED && shared.logic >= MIN_LOGIC &&
        shared.size >= PER_COST * shared.cost
    val isOwn = onlyHandsOn(a, shared) || statesFacts(a, shared) || isMirrored(a, b, shared)
    return shared.takeIf { isMost && isEnough && !isOwn }
}

/** Two short conditions on different numbers or texts may both be right, and are easier to read apart. */
private fun statesFacts(tree: Tree, shared: Shared): Boolean = tree.root.type == "kotlin.Boolean" &&
    shared.size < MIN_CONDITION && shared.differences.any { it.a?.kind == CodeKind.LITERAL }

/** The functions differ only in what they pass to the project function or class that they consist of: it is shared. */
private fun onlyHandsOn(tree: Tree, shared: Shared): Boolean {
    val last = tree.statements.lastOrNull() ?: return true
    val call = if (last.kind == CodeKind.RETURN) last.kids.singleOrNull() ?: last else last
    // An error or an answer with another text.
    val isText = call.kind == CodeKind.NEW &&
        shared.differences.all { it.a?.kind == CodeKind.LITERAL && it.a.type == "kotlin.String" }
    val isOwnCall = (call.kind == CodeKind.CALL || isText) && EXT_PREFIX !in call.name
    return isOwnCall && shared.size - call.size < MIN_SHARED &&
        shared.differences.all { (val need, val a) -> need <= Need.TYPE && (a == null || a.index in call.range) }
}
