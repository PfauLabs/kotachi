package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.Code
import io.pfaulabs.kotachi.semantic.CodeKind
import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.EXT_PREFIX
import io.pfaulabs.kotachi.semantic.Pos

private const val LABEL = 0
private const val TYPE = 1
private const val LOCAL = 2
private const val END = 3
private const val START = 4
private const val STOP = 5

/** What a function does by itself rather than what it is made of. */
private val LOGIC = setOf(
    CodeKind.CALL, CodeKind.OPERATOR, CodeKind.LAZY, CodeKind.ASSIGN, CodeKind.IF, CodeKind.WHEN, CodeKind.LOOP,
    CodeKind.THROW, CodeKind.PATTERN, CodeKind.OTHER,
)
private val WEIGHTLESS = setOf(
    CodeKind.FUNCTION,
    CodeKind.BLOCK,
    CodeKind.BIND,
    CodeKind.ARGUMENT,
    CodeKind.TYPE,
    CodeKind.ENTRY,
    CodeKind.THIS,
    CodeKind.LAMBDA,
)

/** The sketch of a local without anything below it. */
private val VALUE_SKETCH = mix(hashOf(CodeKind.LOCAL.id), 0)

private val CONTEXTS = setOf("suspend", "composable")

/** What copies tend to change. */
private val VARYING = setOf(CodeKind.LITERAL, CodeKind.CONSTANT, CodeKind.LOCAL, CodeKind.THIS)

/** A part of a function; [end] is the number after its last descendant. */
internal class Node(val tree: Tree, val index: Int, private val code: Code, val kids: List<Node>) {
    val end: Int = field(END)
    val label: String = tree.labels[field(LABEL)]
    val kind: CodeKind = CodeKind.of(label)

    /** The label without the kind: a key, a literal, an operator. */
    val name: String = label.substringAfter(' ', "")
    val type: String? = code.types.getOrNull(field(TYPE))
    val local: Int? = field(LOCAL).takeIf { it >= 0 }
    var parent: Node? = null
        private set

    /** What the node adds to [size] and [logic]. */
    val ownSize: Int = if (kind in WEIGHTLESS) 0 else 1
    val ownLogic: Int = if (kind in LOGIC) 1 else 0

    /** How many expressions the subtree has, and how many of them compute, call or decide something. */
    val size: Int
    val logic: Int

    /** Equal for subtrees that are the same but for the types and for which local is which. */
    val outline: Long

    /** As [outline], with any literal, constant or declaration of the project in the place of another. */
    val sketch: Long

    /** The source on one line. */
    val source: String
        get() = if (kind == CodeKind.THIS || (kind == CodeKind.LOCAL && code.locals[local ?: 0] == "this")) {
            "this"
        } else {
            code.text.substring(field(START), field(STOP)).replace(Regex("\\s+"), " ").trim()
        }

    init {
        size = ownSize + kids.sumOf { it.size }
        logic = ownLogic + kids.sumOf { it.logic }
        outline = kids.fold(mix(hashOf(label), kids.size.toLong())) { hash, kid -> mix(hash, kid.outline) }
        // `user.name` and `request.body.name` are both a value to pass.
        val isAccess = kind == CodeKind.GET && kids.all { it.sketch == VALUE_SKETCH }
        sketch = if (isAccess) {
            VALUE_SKETCH
        } else {
            kids.fold(mix(hashOf(sketched()), kids.size.toLong())) { hash, kid -> mix(hash, kid.sketch) }
        }
        kids.forEach { it.parent = this }
    }

    private fun field(field: Int): Int = code.nodes[index * Code.NODE_FIELDS + field]

    private fun sketched(): String = when {
        kind in VARYING -> CodeKind.LOCAL.id
        kind == CodeKind.TYPE -> kind.id
        '|' in label && EXT_PREFIX !in label -> kind.id
        else -> label
    }

    /** From the start of this node to the end of [last]. */
    fun posTo(last: Node): Pos {
        val [line, col] = placeOf(field(START))
        val [endLine, endCol] = placeOf(last.field(STOP))
        return Pos(tree.decl.pos.file, line, col, endLine, endCol)
    }

    private fun placeOf(offset: Int): Pair<Int, Int> {
        val before = code.text.substring(0, offset)
        val lines = before.count { it == '\n' }
        val col = before.length - before.lastIndexOf('\n')
        return code.line + lines to if (lines == 0) code.col + offset else col
    }
}

/** The class of a member function, and the class it extends if that is another one than `Any`. */
internal data class Owner(val key: String, val base: String?, val canExtend: Boolean)

/** The [Code] of a function, ready to be compared. */
internal class Tree(
    val decl: Decl,
    private val code: Code,
    val owner: Owner? = null,
    /** Another key for a function that is a copy of the one by that key. */
    copies: Map<String, String> = emptyMap(),
) : Comparable<Tree> {
    /** What the source says, with the copies that it calls. */
    val ownLabels: List<String> get() = code.labels
    val labels: List<String> = code.labels.map { renamed(it, copies) }

    /** In the order of the source, parents first. */
    val nodes: List<Node> = read(code)
    val root: Node = nodes.first()
    val params: List<Node> = root.kids.takeWhile { it.kind == CodeKind.BIND }
    val statements: List<Node> = root.kids.drop(params.size)
    val callsSuper: Boolean = nodes.any { it.kind == CodeKind.SUPER }

    /** The classes whose instance the function uses or has. */
    val instances: Set<String> =
        nodes.filter { it.kind == CodeKind.THIS }.mapTo(sortedSetOf()) { it.name } + setOfNotNull(owner?.key)

    /** What a caller has to be too: `suspend`, `composable`. */
    val context: Set<String> = root.name.split(' ').filterTo(sortedSetOf()) { it in CONTEXTS }

    val isInline: Boolean = "inline" in root.name.substringBefore('<')

    /** What each type parameter has to be: `<> <reified demo.Marker>`. */
    val typeParameters: String = root.name.dropWhile { it != '<' }

    /** Where each local gets its name. */
    private val binders: Map<Int, Node> =
        nodes.filter { it.local != null && it.kind != CodeKind.LOCAL }.associateBy { it.local ?: -1 }

    /** Locals that can have another value later: they are assigned, or a delegate gives it. */
    private val changing: Set<Int> = nodes.mapNotNullTo(sortedSetOf()) { it.assigned } +
        nodes.filter { it.kind == CodeKind.LET && " by " in " ${it.name}" }
            .mapNotNull { let -> let.kids.firstOrNull { it.kind == CodeKind.BIND }?.local }

    private fun read(code: Code): List<Node> {
        val count = code.nodes.size / Code.NODE_FIELDS
        val made = arrayOfNulls<Node>(count)
        for (index in count - 1 downTo 0) {
            val end = code.nodes[index * Code.NODE_FIELDS + END]
            val kids = generateSequence(made.getOrNull(index + 1)) { made.getOrNull(it.end) }
                .takeWhile { it.index < end }.toList()
            made[index] = Node(this, index, code, kids)
        }

        return made.filterNotNull()
    }

    fun localName(local: Int): String = code.locals[local]

    fun binder(local: Int?): Node? = binders[local]

    /** The local gets its name in [range]. */
    fun isBoundIn(local: Int?, range: IntRange): Boolean = binders[local]?.let { it.index in range } == true

    fun isChanging(local: Int): Boolean = local in changing

    override fun compareTo(other: Tree): Int = compareValuesBy(this, other, { it.decl.pos }, { it.decl.key })
}

/** The label of a call with the key of the function that the called one is a copy of. */
private fun renamed(label: String, copies: Map<String, String>): String {
    val start = "${CodeKind.CALL.id} "
    val key = label.removePrefix(start).removePrefix("?.")
    val known = if (label.startsWith(start)) copies[key] else null
    return if (known == null) label else label.removeSuffix(key) + known
}
