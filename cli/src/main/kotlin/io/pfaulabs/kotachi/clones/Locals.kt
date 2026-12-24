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

    /** What code takes that only one copy has. */
    fun needOfStep(x: Node?, y: Node?): Need {
        val isFree = (x == null || canBePassed(x, bound.keys)) && (y == null || canBePassed(y, boundBack.keys))
        return if (isFree) Need.STEP else Need.IMPOSSIBLE
    }

    private fun isValue(node: Node, inner: Set<Int>): Boolean = node.isFixed && node.outerLocals().none { it in inner }

    /** Whether a lambda can hold the code. */
    private fun canBePassed(node: Node, inner: Set<Int>): Boolean = node.kind !in STATEMENT_PARTS &&
        node.outerLocals().count { it in inner } <= MAX_LAMBDA &&
        (node.kind != CodeKind.OTHER || node.type != null) &&
        !node.isTarget && !node.jumpsOut() && !node.within.isTied() && node.changedLocals().none { it in inner }
}
