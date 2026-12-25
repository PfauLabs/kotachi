package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import kotlin.math.sqrt

/** What a decision in the shared code counts for, and what each thing to pass takes away. */
private const val PER_BRANCH = 4
private const val PER_COST = 2
private const val PER_INPUT = 2

/** A caller that a guard stops has a check and a `return` of its own. */
private const val PER_GUARD = 12

/** The least that is worth a function; one statement is read at a glance and has to be more. */
private const val MIN_FAMILY = 18
private const val MIN_BLOCK = 14
private const val MIN_STATEMENT = 20

/** Much code for few parameters is worth one with less than that: the least of it, and how much for each cost. */
private const val CLEAR_FAMILY = 11
private const val CLEAR_FAMILY_LOGIC = 4
private const val CLEAR_BLOCK = 18
private const val CLEAR_BLOCK_LOGIC = 7
private const val PER_COST_OF_PAIR = 8
private const val PER_COST_OF_GROUP = 5
private const val PER_COST_OF_BLOCK = 6

private val BRANCHES = setOf(CodeKind.IF, CodeKind.WHEN, CodeKind.LOOP, CodeKind.LAZY, CodeKind.THROW)

/** `try`, and a function that an object in the code has. */
private val STEPS = listOf("${CodeKind.OTHER.id} TRY", "${CodeKind.LAMBDA.id} fun")

/** Without any of these, code only says what is constant. */
private val COMPUTING = setOf(
    CodeKind.THIS, CodeKind.IF, CodeKind.WHEN, CodeKind.LOOP, CodeKind.LAZY, CodeKind.THROW, CodeKind.OPERATOR,
    CodeKind.RETURN, CodeKind.YIELD,
)

/** Names of functions that go in two directions, which are easier to read side by side. */
private val DIRECTIONS =
    setOf("prev" to "next", "previous" to "next", "left" to "right", "first" to "last").flatMap { [a, b] ->
        listOf(a to b, b to a)
    }
private val WORD = Regex("[A-Z]?[a-z]+|[A-Z]+(?![a-z])|\\d+")

/** One function in the place of the copies helps: they do enough that is no constant for all that it would take. */
internal val Family.isUseful: Boolean
    get() {
        val perCost = if (others.size > 1) PER_COST_OF_GROUP else PER_COST_OF_PAIR
        val isClear = shared >= maxOf(CLEAR_FAMILY, perCost * differences.totalCost()) &&
            center.root.logic >= CLEAR_FAMILY_LOGIC
        val worth = worth(center.statements, shared, others.size, differences, center.params.size)
        return worth >= (if (isClear) 0 else MIN_FAMILY) && !areDirections(trees)
    }

internal val Cluster.isUseful: Boolean
    get() {
        val shared = best.shared
        val statements = best.a.statements
        val cost = differences.totalCost() + shared.inputs.size + costOf(best.outputs)
        val least = when {
            shared.size >= maxOf(CLEAR_BLOCK, PER_COST_OF_BLOCK * cost) && shared.logic >= CLEAR_BLOCK_LOGIC -> 0
            statements.size == 1 -> MIN_STATEMENT
            else -> MIN_BLOCK
        }
        // The first value comes with the call.
        val passed = shared.inputs.size + costOf(best.outputs.drop(1))
        val worth = worth(statements, shared.size, places.size - 1, differences, passed)
        return worth >= (if (isGuard(best.a)) least + PER_GUARD else least) && !areDirections(places.map { it.tree })
    }

/** What is left of the shared code when each thing to pass is paid for. */
internal val Shared.saved: Int get() = size - PER_COST * cost - PER_INPUT * inputs.size

/** The more [copies] go away the more the shared code is worth, each one less than the one before. */
private fun worth(statements: List<Node>, size: Int, copies: Int, differences: List<Difference>, inputs: Int): Double {
    val code = statements.flatMap { it.within }
    val branches = code.count { it.kind in BRANCHES || STEPS.any { start -> it.label.startsWith(start) } }
    return (size - statements.sumOf { settingsIn(it) }) * sqrt(copies.toDouble()) + PER_BRANCH * branches -
        PER_COST * differences.params.sumOf { it.cost } - PER_INPUT * inputs
}

/** The size of the parts that only say constants, as `put("type", "string")` and `width = 4` in a builder do. */
private fun settingsIn(node: Node): Int {
    val isSetting = node.within.all { part ->
        part.kind !in COMPUTING && (part.kind != CodeKind.LOCAL || part.source == "this")
    }
    return if (isSetting) node.size else node.kids.sumOf { settingsIn(it) }
}

/** `prevLeaf` and `nextLeaf`. */
private fun areDirections(trees: List<Tree>): Boolean {
    val [a, b] = trees.take(2).map { tree -> WORD.findAll(tree.decl.name).map { it.value.lowercase() }.toList() }
    val differing = a.zip(b).filter { [x, y] -> x != y }
    return a.size == b.size && differing.isNotEmpty() && differing.all { it in DIRECTIONS }
}
