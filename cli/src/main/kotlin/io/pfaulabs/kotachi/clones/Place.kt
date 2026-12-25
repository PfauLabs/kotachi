package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import io.pfaulabs.kotachi.semantic.Pos
import java.util.TreeMap
import java.util.TreeSet

/** Statements of one function that stand next to each other. */
internal data class Place(val first: Node, val last: Node) {
    val tree: Tree get() = first.tree
    val end: Int get() = last.end
    val pos: Pos get() = first.posTo(last)

    val nodes: List<Node> get() = tree.nodes.subList(first.index, end)
    val statements: List<Node>
        get() = first.parent?.kids.orEmpty().filter { it.index in first.index..last.index }

    /** All that the function does, or the value that it returns. */
    val isWhole: Boolean
        get() = statements == tree.statements || tree.statements.singleOrNull()
            ?.let { it.kind == CodeKind.RETURN && it.kids.singleOrNull() === first } == true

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
    val canLeave = endsBoth || listOf(place, other).all { isGuard(it) }
    // From another function too, a call of the one that has both places is that call.
    val isTied = place.nodes.isTied(canRecur = place.tree === other.tree)
    return !isTied && (!leaves || canLeave) && !narrows(place) && !sharesWithLater(place)
}

/**
 * The statements leave the function only with one constant, as `if (!confirm()) return` does: a function for them can
 * tell whether to go on, or give null for a value.
 */
internal fun isGuard(place: Place): Boolean {
    val returns = place.nodes.filter { it.kind == CodeKind.RETURN }
    val values = returns.mapTo(TreeSet()) { node -> node.kids.joinToString { it.source } }
    val isConstant = returns.all { node -> node.kids.all { it.size <= 1 && it.kind in CONSTANTS } }
    val isOther = place.nodes.any { it.kind != CodeKind.RETURN && it.kind in LEAVING && it.jumpsOut() }
    val isNullable = outputs(place).any { place.tree.binder(it)?.type?.endsWith("?") != false }
    // Without code after it, every path leaves.
    val goesOn = place.last != place.tree.statements.last() || place.tree.root.type == "kotlin.Unit"
    return values.size == 1 && isConstant && !isOther && !isNullable && goesOn &&
        place.last.kind != CodeKind.RETURN && !givesValue(place)
}

private val CONSTANTS = setOf(CodeKind.LITERAL, CodeKind.CONSTANT)
private val LEAVING = setOf(CodeKind.YIELD, CodeKind.BREAK)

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

/** The lambda is for an inline function, which runs it before it returns. */
internal fun runsNow(lambda: Node): Boolean = lambda.name.startsWith("inline")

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
private fun valueKey(node: Node): String? = if (node.kind == CodeKind.GET || node.kind == CodeKind.READ) {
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
    val call = around?.takeIf {
        it.kind == CodeKind.LAMBDA && runsNow(it)
    }?.parent?.takeIf { it.type == kids.lastOrNull()?.type }
    return when {
        isStatement -> false
        around.kind == CodeKind.BLOCK || isBranch() -> around.isTaken()
        else -> call?.isTaken() ?: true
    }
}

/** What runs in one case, and not the condition of it. */
private fun Node.isBranch(): Boolean {
    val siblings = parent?.kids.orEmpty()
    return (parent?.kind == CodeKind.IF && siblings.first() !== this) || kind == CodeKind.ENTRY ||
        (parent?.kind == CodeKind.ENTRY && siblings.last() === this)
}
