package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import io.pfaulabs.kotachi.semantic.EXT_PREFIX
import io.pfaulabs.kotachi.semantic.Pos
import java.util.TreeSet

/** Checks that make the compiler treat a value as non-null, or of another type, in the code after them. */
private val CHECKS = Regex("""ext\|kotlin\.(require|check|requireNotNull|checkNotNull|contracts\.contract)|^post!!""")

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

/** The lambda is for a function of the standard library, which runs it in place, as nearly all of them do. */
private fun runsNow(lambda: Node): Boolean =
    lambda.parent?.name?.removePrefix("?.")?.startsWith("${EXT_PREFIX}kotlin.") == true

/** The code after the statements relies on what they checked: `requireNotNull(x)`, then `x.size`. */
private fun narrows(place: Place): Boolean {
    val checks = place.nodes.any { it.kind == CodeKind.THROW || CHECKS.containsMatchIn(it.name) }
    if (!checks) {
        return false
    }

    val used = place.nodes.mapNotNullTo(TreeSet()) { it.local }
    return place.after.any { node ->
        node.kind == CodeKind.LOCAL && node.local in used && node.type != place.tree.binder(node.local)?.type
    }
}

/** The statements end a block with an expression, whose value the code around the block may take. */
internal fun givesValue(place: Place): Boolean =
    place.last.parent?.kids?.last() == place.last && place.last.type?.let { it != "kotlin.Unit" } == true

/** The locals that the statements bind or change and the code around them uses. */
internal fun outputs(place: Place): Set<Int> {
    val range = place.first.index..<place.end
    val isInside = { local: Int -> place.tree.isBoundIn(local, range) }
    val changed = place.nodes.mapNotNull { it.assigned }.filterNot(isInside)
    val used = place.after.filter { it.kind == CodeKind.LOCAL }.mapNotNull { it.local }.filter(isInside)
    return (changed + used).toCollection(TreeSet())
}
