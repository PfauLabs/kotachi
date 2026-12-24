package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.Code
import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.TreeSet

internal const val EXTERNAL = "ext|"

/** Nodes that a caller can evaluate before the call: they give one value and have no effect. */
private val FIXED = setOf(
    CodeKind.LITERAL,
    CodeKind.CONSTANT,
    CodeKind.LOCAL,
    CodeKind.THIS,
    CodeKind.GET,
    CodeKind.TEMPLATE,
)

/** Of the first words of a [CodeKind.OTHER], those of classes and objects that are written in a function. */
private val CLASSES = listOf("OBJECT", "CLASS")

internal val Node.range: IntRange get() = index..<end

/** The node and all below it, in the order of the source. */
internal val Node.within: List<Node> get() = tree.nodes.subList(index, end)

/** From the closest to the function. */
internal val Node.ancestors: Sequence<Node> get() = generateSequence(parent) { it.parent }

/** The local that an assignment changes. */
internal val Node.assigned: Int? get() = if (kind == CodeKind.ASSIGN) kids.firstOrNull()?.local else null

/** Whether the code gives the same value wherever it runs and does nothing else. */
internal val Node.isFixed: Boolean
    get() = within.all { node -> node.kind in FIXED && node.local?.let { tree.isChanging(it) } != true }

/** What each jump leaves. */
private val JUMPS = sortedMapOf(CodeKind.YIELD to CodeKind.LAMBDA, CodeKind.BREAK to CodeKind.LOOP)

/** Whether running the subtree can leave it for another place than its end, an exception aside. */
internal fun Node.jumpsOut(): Boolean = within.any { node ->
    val target = JUMPS[node.kind]
    val left = node.ancestors.takeWhile { it.index >= index }.count { it.kind == target }
    node.kind == CodeKind.RETURN || (target != null && left <= node.name.substringBefore(' ').toInt())
}

/** Locals of the rest of the function that the subtree uses. */
internal fun Node.outerLocals(): Set<Int> = within.filter { it.kind == CodeKind.LOCAL }
    .mapNotNullTo(TreeSet()) { it.local }
    .filterTo(TreeSet()) { local -> tree.binder(local)?.let { it.index in range } != true }

/** Locals of the rest of the function that the subtree changes. */
internal fun Node.changedLocals(): Set<Int> = within.mapNotNullTo(TreeSet()) { it.assigned }
    .filterTo(TreeSet()) { local -> tree.binder(local)?.let { it.index in range } != true }

/** Whether code uses members of an object or a class that is written in the function around it, or `super`. */
internal fun List<Node>.isTied(): Boolean = any { node ->
    val isUnnamed = node.kind != CodeKind.LITERAL && Code.UNNAMED in node.name
    node.kind == CodeKind.SUPER || (isUnnamed && !isInOwnClass(node, first().index))
}

private fun isInOwnClass(node: Node, from: Int): Boolean = node.ancestors.takeWhile { it.index >= from }
    .any { around -> around.kind == CodeKind.OTHER && CLASSES.any { around.name.startsWith(it) } }
