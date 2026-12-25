package io.pfaulabs.kotachi.clones

import java.util.TreeMap

/** Smaller subtrees say little: `x.size` is everywhere. */
private const val MIN_SUBTREE = 3
private const val MIN_FUNCTION = 8

/** A shape that more functions have than this pairs only neighbours. */
private const val COMMON = 24

private const val NEIGHBOURS = 8

/** The part of the smaller function, one in this many, that two functions have to share to be compared. */
private const val SHARED_PART = 16

/** As many shared subtrees are enough for a block in two long functions. */
private const val ENOUGH = 8

/** The pairs of [trees] that share enough subtrees to be worth comparing, in the order of the trees. */
internal fun candidates(trees: List<Tree>): List<Pair<Tree, Tree>> {
    val shared = TreeMap<Pair<Int, Int>, Int>(compareBy({ it.first }, { it.second }))
    for (counts in usersBySketch(trees).values.filter { it.size > 1 }) {
        val users = counts.entries.toList()
        val reach = if (users.size > COMMON) NEIGHBOURS else COMMON
        for ([position, first] in users.withIndex()) {
            for ([second, uses] in users.subList(position + 1, minOf(position + 1 + reach, users.size))) {
                shared.merge(first.key to second, minOf(first.value, uses), Int::plus)
            }
        }
    }

    return shared.entries.mapNotNull { [pair, count] ->
        val a = trees[pair.first]
        val b = trees[pair.second]
        (a to b).takeIf { count >= ENOUGH || count * SHARED_PART >= minOf(a.root.size, b.root.size) }
    }
}

/** How often each function, by its number, has a subtree of each shape. */
private fun usersBySketch(trees: List<Tree>): Map<Long, Map<Int, Int>> {
    val uses = TreeMap<Long, TreeMap<Int, Int>>()
    for ([index, tree] in trees.withIndex()) {
        if (tree.root.size >= MIN_FUNCTION) {
            tree.nodes.filter { it.size >= MIN_SUBTREE }.forEach { node ->
                uses.getOrPut(node.sketch) { TreeMap() }.merge(index, 1, Int::plus)
            }
        }
    }

    return uses
}
