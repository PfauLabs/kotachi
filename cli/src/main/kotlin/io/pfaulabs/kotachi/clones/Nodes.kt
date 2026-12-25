package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.Code
import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.TreeSet

/** Nodes that a caller can evaluate before the call: they give one value and have no effect. */
private val FIXED = setOf(
    CodeKind.LITERAL,
    CodeKind.CONSTANT,
    CodeKind.LOCAL,
    CodeKind.THIS,
    CodeKind.GET,
    CodeKind.TEMPLATE,
)

/** Values that never change, as the text around them does not. */
private val TEXT_TYPES = listOf("String", "Char", "Boolean", "Byte", "Short", "Int", "Long", "Float", "Double")
    .flatMapTo(TreeSet<String?>(nullsFirst())) { listOf("kotlin.$it", "kotlin.$it?") }

/** `R.string.title`, which Java code could change and nobody does. */
private val RESOURCE = Regex("""\.R\.[a-z]+\.\w+$""")
private val ASSIGN_CALL = Regex("^\\S+ .*Assign(?![\\w.])")

/** Of the first words of a [CodeKind.OTHER], those of classes and objects that are written in a function. */
private val CLASSES = listOf("OBJECT", "CLASS")

internal val Node.range: IntRange get() = index..<end

/** The node and all below it, in the order of the source. */
internal val Node.within: List<Node> get() = tree.nodes.subList(index, end)

/** From the closest to the function. */
internal val Node.ancestors: Sequence<Node> get() = generateSequence(parent) { it.parent }

/** The local that an assignment changes; `list += x` on a `val` calls `plusAssign` and changes none. */
internal val Node.assigned: Int?
    get() = if (kind == CodeKind.ASSIGN && !ASSIGN_CALL.containsMatchIn(name)) kids.firstOrNull()?.local else null

/** What an assignment writes to. */
internal val Node.isTarget: Boolean get() = parent?.kind == CodeKind.ASSIGN && parent?.kids?.first() === this

/** Whether the code gives the same value wherever it runs and does nothing else. */
internal val Node.isFixed: Boolean
    get() = within.all { node ->
        val isStable = node.local?.let { tree.isChanging(it) || node.isNarrowed } != true
        // The text of a list is another one when the list changes.
        val isText = node.parent?.kind != CodeKind.TEMPLATE || node.type in TEXT_TYPES
        (node.kind in FIXED || RESOURCE.containsMatchIn(node.name)) && isStable && isText
    }

/** The compiler knows more about the local here than its declaration says: `user` after `user != null`. */
private val Node.isNarrowed: Boolean get() = kind == CodeKind.LOCAL && type != tree.binder(local)?.type

/** A call of the function that the code is in. */
internal val Node.isRecursion: Boolean get() = kind == CodeKind.CALL && name.removePrefix("?.") == "self"

/** What each jump leaves. */
private val JUMPS = sortedMapOf(CodeKind.YIELD to CodeKind.LAMBDA, CodeKind.BREAK to CodeKind.LOOP)

/** Whether running the subtree can leave it for another place than its end, an exception aside. */
internal fun Node.jumpsOut(): Boolean = within.any { node ->
    val target = JUMPS[node.kind]
    val left = node.ancestors.takeWhile { it.index >= index }.count { it.kind == target }
    val depth = node.name.substringBefore(' ').toIntOrNull() ?: 0
    node.kind == CodeKind.RETURN || (target != null && depth !in 0..<left)
}

/** Locals of the rest of the function that the subtree uses. */
internal fun Node.outerLocals(): Set<Int> = within.filter { it.kind == CodeKind.LOCAL }
    .mapNotNullTo(TreeSet()) { it.local }
    .filterTo(TreeSet()) { !tree.isBoundIn(it, range) }

/** Locals of the rest of the function that the subtree changes. */
internal fun Node.changedLocals(): Set<Int> = within.mapNotNullTo(TreeSet()) { it.assigned }
    .filterTo(TreeSet()) { !tree.isBoundIn(it, range) }

/** Whether code only works where it is: it calls its own function, `super`, or members of a class written around it. */
internal fun List<Node>.isTied(canRecur: Boolean = false): Boolean = any { node ->
    node.kind == CodeKind.SUPER || (node.isRecursion && !canRecur) || isUnnamed(node)
}

/** Whether the code uses what only the code around it can name: a parameter of the constructor, a local class. */
internal fun List<Node>.usesUnnamed(): Boolean = any { isUnnamed(it) }

private fun List<Node>.isUnnamed(node: Node): Boolean =
    node.kind != CodeKind.LITERAL && Code.UNNAMED in node.name && !isInOwnClass(node, first().index)

private fun isInOwnClass(node: Node, from: Int): Boolean = node.ancestors.takeWhile { it.index >= from }
    .any { around -> around.kind == CodeKind.OTHER && CLASSES.any { around.name.startsWith(it) } }
