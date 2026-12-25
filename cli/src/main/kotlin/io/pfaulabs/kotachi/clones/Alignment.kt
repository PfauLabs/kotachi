package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.HashMap // determinism: lookup only

/** Longer lists line up at their equal ends only. */
private const val LONG_LIST = 200

/** Two items of two lists that go together, with their positions. */
internal data class Aligned(val atA: Int, val atB: Int, val a: Node, val b: Node)

/** `val x = 1` and `var x = 1` are declarations alike. */
internal fun isSameHead(x: Node, y: Node): Boolean = x.label == y.label || (
    x.kind == CodeKind.LET && y.kind == CodeKind.LET &&
        x.name.replace("var", "val") == y.name.replace("var", "val")
    )

/** [inner] of [outer], which is of the first copy or the second, stands for all of the other's code. */
internal class Inner(val outer: Node, val inner: Node, val isFirst: Boolean, val shared: Int)

/** What the code around a value has to save by being recognized. */
private const val PER_WRAP = 3
private val WRAPPING = setOf(CodeKind.CALL, CodeKind.GET, CodeKind.READ, CodeKind.LAZY)

/** The receiver of a call or its first argument. */
private fun inner(node: Node): List<Node> = if (node.kind in WRAPPING) {
    node.kids.take(2).filter { it.kind != CodeKind.ARGUMENT && it.kind != CodeKind.TYPE && it.size > 1 }
} else {
    emptyList()
}

/** Calls, which may pass more or fewer arguments. */
internal fun isCall(x: Node, y: Node): Boolean = x.kind == CodeKind.CALL && y.kind == CodeKind.CALL

/** Lines up statements of two functions, in their order, so that they share the most. */
internal class Alignment(private val twins: Twins) {
    private val estimates = HashMap<Long, Int>() // determinism: lookup only

    /** About how many expressions the subtrees share. */
    fun estimate(x: Node, y: Node): Int = if (x.outline == y.outline) {
        x.size
    } else {
        estimates.getOrPut(x.index.toLong() shl Int.SIZE_BITS or y.index.toLong()) { estimated(x, y) }
    }

    /** The part of one node that is the other when the rest is code around it: `x.trim()` for `x`. */
    fun inner(x: Node, y: Node): Inner? {
        val direct = direct(x, y)
        val ofFirst = inner(x).map { Inner(x, it, true, estimate(it, y)) }
        val ofSecond = inner(y).map { Inner(y, it, false, estimate(x, it)) }
        return (ofFirst + ofSecond)
            .filter { it.shared > direct + PER_WRAP && it.shared * 2 >= minOf(x.size, y.size) }
            .maxByOrNull { it.shared }
    }

    private fun estimated(x: Node, y: Node): Int = inner(x, y)?.shared ?: direct(x, y)

    private fun direct(x: Node, y: Node): Int {
        val isBlock = x.kind == CodeKind.BLOCK || y.kind == CodeKind.BLOCK
        return when {
            isBlock -> align(x.statements(), y.statements()).sumOf { (val a, val b) -> estimate(a, b) }

            x.kind != y.kind -> 0

            x.kind == CodeKind.WHEN -> align(x.kids, y.kids).sumOf { (val a, val b) -> estimate(a, b) }

            x.kids.size != y.kids.size && !isCall(x, y) -> 0

            x.kids.size != y.kids.size -> align(x.kids, y.kids).sumOf { (val a, val b) -> estimate(a, b) }

            else -> {
                val own = if (twins.areAlike(x, y)) x.ownSize else 0
                own + x.kids.zip(y.kids).sumOf { [kidX, kidY] -> estimate(kidX, kidY) }
            }
        }
    }

    fun align(itemsX: List<Node>, itemsY: List<Node>): List<Aligned> {
        val shorter = minOf(itemsX.size, itemsY.size)
        val head = (0..<shorter).takeWhile { itemsX[it].outline == itemsY[it].outline }.size
        val tail = (1..shorter - head)
            .takeWhile { itemsX[itemsX.size - it].outline == itemsY[itemsY.size - it].outline }.size
        val pairs = (0..<head).mapTo(ArrayList()) { Aligned(it, it, itemsX[it], itemsY[it]) }
        val middleX = itemsX.subList(head, itemsX.size - tail)
        val middleY = itemsY.subList(head, itemsY.size - tail)
        if (maxOf(middleX.size, middleY.size) <= LONG_LIST) {
            search(middleX, middleY).mapTo(pairs) { it.copy(atA = it.atA + head, atB = it.atB + head) }
        }

        (tail downTo 1).mapTo(pairs) { back ->
            val atX = itemsX.size - back
            val atY = itemsY.size - back
            Aligned(atX, atY, itemsX[atX], itemsY[atY])
        }
        return pairs
    }

    /** The common subsequence that is worth the most. */
    private fun search(itemsX: List<Node>, itemsY: List<Node>): List<Aligned> {
        val best = Array(itemsX.size + 1) { IntArray(itemsY.size + 1) }
        for (atX in itemsX.indices.reversed()) {
            for (atY in itemsY.indices.reversed()) {
                val worth = worth(itemsX[atX], itemsY[atY])
                val paired = if (worth == 0) 0 else worth + best[atX + 1][atY + 1]
                best[atX][atY] = maxOf(paired, best[atX + 1][atY], best[atX][atY + 1])
            }
        }

        val pairs = ArrayList<Aligned>()
        var atX = 0
        var atY = 0
        while (atX < itemsX.size && atY < itemsY.size) {
            val worth = worth(itemsX[atX], itemsY[atY])
            if (worth > 0 && best[atX][atY] == worth + best[atX + 1][atY + 1]) {
                pairs += Aligned(atX, atY, itemsX[atX], itemsY[atY])
                atX++
                atY++
            } else if (best[atX][atY] == best[atX + 1][atY]) {
                atX++
            } else {
                atY++
            }
        }

        return pairs
    }

    /** What lining up two items brings: nothing when they have too little in common to be one that was changed. */
    private fun worth(x: Node, y: Node): Int {
        val shared = estimate(x, y)
        return when {
            x.outline == y.outline -> maxOf(shared, 1)
            shared * 2 >= maxOf(x.size, y.size) -> shared
            else -> if (givesTheSame(x, y)) 1 else 0
        }
    }

    /** Two `val`s of one type and name, or two results: other values in one place. */
    private fun givesTheSame(x: Node, y: Node): Boolean {
        val bindX = x.kids.lastOrNull()
        val bindY = y.kids.lastOrNull()
        return when {
            x.kind != y.kind || bindX == null || bindY == null -> false
            x.kind == CodeKind.RETURN -> true
            x.kind != CodeKind.LET || bindX.type != bindY.type -> false
            else -> bindX.local?.let { x.tree.localName(it) } == bindY.local?.let { y.tree.localName(it) }
        }
    }
}

/** Those of a block, or the node itself as the only one. */
internal fun Node.statements(): List<Node> = if (kind == CodeKind.BLOCK) kids else listOf(this)
