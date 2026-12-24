package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import io.pfaulabs.kotachi.semantic.EXT_PREFIX
import io.pfaulabs.kotachi.semantic.Pos
import java.util.TreeMap
import java.util.TreeSet

/** Functions of the standard library that run a lambda before they return: not `lazy`, sequences or threads. */
private val EAGER = Regex(
    """${Regex.escape(EXT_PREFIX)}kotlin\.((collections|text|io)\.)?""" +
        """(?!(lazy|groupingBy|withDefault|Sequence|Iterable|Iterator|sequence|iterator)(?![\w]))\w+(?![\w.])""",
)

/** Statements of one function that stand next to each other. */
internal data class Place(val first: Node, val last: Node) {
    val tree: Tree get() = first.tree
    val end: Int get() = last.end
    val pos: Pos get() = first.posTo(last)
    val nodes: List<Node> get() = tree.nodes.subList(first.index, end)
    val statements: List<Node>
        get() = first.parent?.kids.orEmpty().filter { it.index in first.index..last.index }

    /** The code of the function after the statements. */
    val after: List<Node> get() = tree.nodes.subList(end, tree.nodes.size)

    fun holds(other: Place): Boolean = tree == other.tree && first.index <= other.first.index && other.end <= end

    /** Both are about the same code: they have more in common than either has alone. */
    fun isSame(other: Place): Boolean {
        val common = minOf(end, other.end) - maxOf(first.index, other.first.index)
        return tree == other.tree && common * 2 >= maxOf(end, other.end) - minOf(first.index, other.first.index)
    }
}

/** A function can hold the statements, and the code around them works without them. */
internal fun canMove(place: Place, other: Place): Boolean {
    // A `return` stays one when both functions end with the code.
    val endsBoth = listOf(place, other).all { it.last == it.tree.statements.last() } &&
        place.tree.root.type == other.tree.root.type
    val leaves = place.statements.any { it.jumpsOut() }
    return !place.nodes.isTied() && (!leaves || endsBoth) && !narrows(place) && !sharesWithLater(place)
}

/**
 * A lambda of the statements that may run later uses a local that changes and that the rest of the function uses too:
 * the function that the statements move to would have a copy of it.
 */
private fun sharesWithLater(place: Place): Boolean {
    val usedAfter = place.after.mapNotNullTo(TreeSet()) { it.local }
    return place.nodes.any { node ->
        val local = node.local
        val isShared = local != null && place.tree.isChanging(local) &&
            (local in usedAfter || place.tree.binder(local)?.let { it.index < place.first.index } == true)
        isShared && node.ancestors.takeWhile { it.index >= place.first.index }
            .any { it.kind == CodeKind.LAMBDA && !runsNow(it) }
    }
}

/** The lambda is for a function of the standard library that runs it in place. */
internal fun runsNow(lambda: Node): Boolean =
    lambda.parent?.let { it.kind == CodeKind.CALL && EAGER.matchesAt(it.name.removePrefix("?."), 0) } == true

/** The code after the statements relies on what they checked: `requireNotNull(x)`, then `x.size`. */
internal fun narrows(place: Place): Boolean {
    val typesBefore = TreeMap<String, String>()
    place.nodes.forEach { node -> valueKey(node)?.let { typesBefore.putIfAbsent(it, node.type.orEmpty()) } }
    return place.after.any { node ->
        val before = valueKey(node)?.let { typesBefore[it] }
        before != null && before != node.type.orEmpty() && !place.tree.isDeclaredAs(node)
    }
}

/** The use has the type of the declaration: a check before the code counts no more, after an assignment. */
private fun Tree.isDeclaredAs(node: Node): Boolean =
    node.kind == CodeKind.LOCAL && node.type == binder(node.local)?.type

/** Names a value that the compiler may know more about after a check: a local or a `val`. */
private fun valueKey(node: Node): String? = if (node.kind == CodeKind.GET) {
    node.source
} else {
    node.local?.takeIf { node.kind == CodeKind.LOCAL }?.toString()
}

/** The statements end with an expression whose value the code around them takes. */
internal fun givesValue(place: Place): Boolean = place.last.type !in setOf(null, "kotlin.Unit") && place.last.isTaken()

private fun Node.isTaken(): Boolean {
    val around = parent
    val isStatement = around == null || around.kind == CodeKind.FUNCTION || around.kind == CodeKind.LOOP ||
        (around.kind == CodeKind.BLOCK && around.kids.last() != this)
    // `lock.withLock { count++ }` gives what the lambda gives.
    val call = around?.takeIf { it.kind == CodeKind.LAMBDA }?.parent?.takeIf { it.type == kids.lastOrNull()?.type }
    return when {
        isStatement -> false
        around.kind == CodeKind.BLOCK -> around.isTaken()
        else -> call?.isTaken() ?: true
    }
}

/** The locals that the statements bind or change and the code around them uses. */
internal fun outputs(place: Place): Set<Int> {
    val range = place.first.index..<place.end
    val isInside = { local: Int -> place.tree.isBoundIn(local, range) }
    val changed = place.nodes.mapNotNull { it.assigned }.filterNot(isInside)
    val used = place.after.filter { it.kind == CodeKind.LOCAL }.mapNotNull { it.local }.filter(isInside)
    return (changed + used).toCollection(TreeSet())
}
