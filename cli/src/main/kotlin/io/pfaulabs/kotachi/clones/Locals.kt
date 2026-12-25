package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.TreeMap

/** What a lambda for a part of the code takes at most. */
internal const val MAX_LAMBDA = 4

/** They mean something only as a part of the code around them. */
private val STATEMENT_PARTS = setOf(
    CodeKind.LET,
    CodeKind.BIND,
    CodeKind.ENTRY,
    CodeKind.ARGUMENT,
    CodeKind.TYPE,
    CodeKind.PATTERN,
)

/**
 * Two inputs of the copies trade places, as `left` and `right` in code and its mirror image: one function for both
 * would have to be called with its arguments the wrong way round.
 */
internal fun isMirrored(a: Tree, b: Tree, shared: Shared): Boolean {
    val names = shared.inputs.associateTo(TreeMap()) { [x, y] -> a.localName(x) to b.localName(y) }
    return names.any { [x, y] -> x != y && names[y] == x }
}

/** Which locals of two copies stand for one another. */
internal class Locals {
    /** Bound inside the compared code, both ways. */
    val bound = TreeMap<Int, Int>()
    private val boundBack = TreeMap<Int, Int>()

    fun bind(x: Int, y: Int) {
        bound[x] = y
        boundBack[y] = x
    }

    /** Both are from outside the compared code. */
    fun areOuter(x: Int, y: Int): Boolean = x !in bound && y !in boundBack

    /** What passing both pieces of code to a shared function takes. */
    fun needOf(x: Node, y: Node): Need = when {
        !canBePassed(x, bound.keys) || !canBePassed(y, boundBack.keys) -> Need.IMPOSSIBLE
        isValue(x, bound.keys) && isValue(y, boundBack.keys) -> Need.VALUE
        else -> Need.FUNCTION
    }

    /** Lambdas can hold statements that one copy has where the other has none or others. */
    fun areFree(itemsX: List<Node>, itemsY: List<Node>): Boolean =
        isFree(itemsX, bound.keys) && isFree(itemsY, boundBack.keys)

    /** What the code of [outer] around [inner] takes, which only the first or the second copy has. */
    fun needOfWrap(outer: Node, inner: Node, isFirst: Boolean): Need {
        val around = outer.within.filter { it.index !in inner.range }
        val used = around.filter { it.kind == CodeKind.LOCAL }.mapNotNull { it.local }.toSet()
        val inside = if (isFirst) bound.keys else boundBack.keys
        val isFree = used.count { it in inside && !outer.tree.isBoundIn(it, outer.range) } <= MAX_LAMBDA &&
            !outer.isTarget && !outer.jumpsOut() && !around.isTied()
        return if (isFree) Need.FUNCTION else Need.IMPOSSIBLE
    }

    private fun isFree(items: List<Node>, inner: Set<Int>): Boolean {
        if (items.isEmpty()) {
            return true
        }

        val place = Place(items.first(), items.last())
        val used = place.nodes.filter { it.kind == CodeKind.LOCAL }.mapNotNull { it.local }.distinct()
        return !place.nodes.isTied() && items.none { it.jumpsOut() } && used.count { it in inner } <= MAX_LAMBDA
    }

    private fun isValue(node: Node, inner: Set<Int>): Boolean = node.isFixed && node.outerLocals().none { it in inner }

    /** Whether a lambda can hold the code. */
    private fun canBePassed(node: Node, inner: Set<Int>): Boolean = node.kind !in STATEMENT_PARTS &&
        node.outerLocals().count { it in inner } <= MAX_LAMBDA &&
        (node.kind != CodeKind.OTHER || node.type != null) &&
        !node.isTarget && !node.jumpsOut() && !node.within.isTied() && node.changedLocals().none { it in inner }
}
