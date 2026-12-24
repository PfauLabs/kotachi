package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.TreeMap

/** They mean something only as a part of the code around them. */
private val STATEMENT_PARTS = setOf(
    CodeKind.LET,
    CodeKind.BIND,
    CodeKind.ENTRY,
    CodeKind.ARGUMENT,
    CodeKind.TYPE,
)

/** Which locals of two copies stand for one another. */
internal class Locals {
    /** Bound inside the compared code, both ways. */
    val bound = TreeMap<Int, Int>()
    private val boundBack = TreeMap<Int, Int>()
    val inputs = LinkedHashSet<Pair<Int, Int>>()

    fun bind(x: Int, y: Int) {
        bound[x] = y
        boundBack[y] = x
    }

    /** Whether they are the same in both copies; two from outside the compared code are an input of it. */
    fun match(x: Int, y: Int): Boolean {
        if (x !in bound && y !in boundBack) {
            inputs += x to y
            return true
        }

        return bound[x] == y
    }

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
        !node.jumpsOut() && !node.within.isTied() && node.changedLocals().none { it in inner }
}
