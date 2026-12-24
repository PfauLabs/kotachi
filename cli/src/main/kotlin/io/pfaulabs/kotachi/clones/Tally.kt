package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.Code
import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.TreeMap

/** What two pieces of code share so far, and where they differ. */
internal class Tally(private val twins: Twins, private val locals: Locals) {
    var size = 0
        private set
    var logic = 0
        private set
    val differences = ArrayList<Difference>()

    /** Uses of locals from outside the compared code, by the two that stand for one another. */
    private val inputs = LinkedHashMap<Pair<Int, Int>, List<Pair<Node, Node>>>()

    fun addInput(x: Node, y: Node) {
        inputs.merge((x.local ?: 0) to (y.local ?: 0), listOf(x to y)) { known, next -> known + next }
    }

    fun count(node: Node) {
        size += node.ownSize
        logic += node.ownLogic
    }

    operator fun plusAssign(other: Tally) {
        size += other.size
        logic += other.logic
        differences += other.differences
        other.inputs.values.flatten().forEach { [x, y] -> addInput(x, y) }
    }

    /** The differences as parameters: one for each thing, however often it differs. */
    fun toShared(): Shared {
        // The first use tells which input stands for which; another pair of them is one more value to pass.
        val paired = LinkedHashSet<Pair<Int, Int>>()
        val crossed = inputs.filterKeys { [x, y] ->
            val isFree = paired.none { [otherX, otherY] -> otherX == x || otherY == y }
            if (isFree) {
                paired += x to y
            }

            !isFree
        }
        crossed.values.flatten().forEach { [x, y] -> add(locals.needOf(x, y), x, y) }
        val differences = TreeMap<String, Difference>()
        this.differences.forEach { differences.merge(it.meaning, it, Difference::merged) }

        val ordered =
            withoutNarrowed(differences.values).sortedWith(
                compareBy({ (val a, val b) -> (a ?: b)?.index ?: -1 }, { it.meaning }),
            )
        return Shared(size, logic, ordered, paired, locals.bound)
    }

    /** Passes what the nodes themselves are about, with the code below them shared. */
    fun addHead(x: Node, y: Node) {
        val need = headNeed(x, y)
        when {
            need == Need.TYPE -> addType(x.name, y.name, x.parent?.kind !in CREATING || x.parent?.isReified == true)

            need != null -> {
                val meaning = "head|${x.label}|${y.label}"
                val [textX, textY] = textsOf(x, y, ::headText)
                differences += Difference(need, x, y, textX, textY, meaning)
            }
        }
    }

    fun addMember(x: Node, y: Node) {
        if (x.kind != CodeKind.THIS) {
            val name = simpleName(x.name)
            differences += Difference(Need.MEMBER, x, y, name, name, "member|$name")
            addTypes(x, y)
        }
    }

    /** Both use a class of their own by the name [nested]. */
    fun addClass(nested: String) {
        differences += Difference(Need.CLASS, null, null, nested, nested, "class|$nested")
    }

    fun addWhole(x: Node, y: Node) {
        val need = locals.needOf(x, y)
        add(need, x, y)
        if (need != Need.IMPOSSIBLE) {
            addTypes(x, y)
        }
    }

    fun add(need: Need, x: Node?, y: Node?) {
        val meaning = listOf("whole", x?.identity() ?: "", y?.identity() ?: "").joinToString("|")
        val [textX, textY] = textsOf(x, y, Node::source)
        differences += Difference(need, x, y, textX, textY, meaning)
    }

    /** [areResults]: one function cannot give a null to those that never do. */
    fun addTypes(x: Node, y: Node, areResults: Boolean = false) {
        val typeX = x.type
        val typeY = y.type
        val isKnown = typeX != null && typeY != null && typeX != typeY && !twins.areSame(typeX, typeY)
        // `null` is a value of any nullable type.
        if (isKnown && typeX != NULL_TYPE && typeY != NULL_TYPE) {
            addType(typeX, typeY, x.isReified, areResults)
        }
    }

    private fun addType(typeX: String, typeY: String, isReified: Boolean, areResults: Boolean = false) {
        twins.nestedClass(typeX, typeY)?.let {
            addClass(it)
            return
        }

        val [partX, partY] = differingPart(typeX, typeY)
        // The nullable type does for both when the code on it is the same.
        val isNullability = partX.removeSuffix("?") == partY.removeSuffix("?") || "?" in setOf(partX, partY)
        if (areResults || !isNullability) {
            val meaning = "type|$partX|$partY"
            differences += Difference(Need.TYPE, null, null, shortType(partX), shortType(partY), meaning, isReified)
        }
    }
}

/** Their type arguments are mostly erased. */
private val CREATING = setOf(CodeKind.CALL, CodeKind.NEW, CodeKind.TYPE)

private val CALLABLE = setOf(CodeKind.CALL, CodeKind.NEW, CodeKind.GET, CodeKind.READ)

/** What it takes to pass the head of [x] and [y] by itself; null when it costs nothing. */
private fun headNeed(x: Node, y: Node): Need? {
    // A copy of ten properties into one class or another is no logic, and ten arguments of a lambda no help.
    val isMapping = x.kind == CodeKind.NEW && x.kids.size > MAX_LAMBDA
    val isCallable =
        x.kind in CALLABLE && !isMapping && !x.isTarget && x.name.startsWith("?.") == y.name.startsWith("?.")
    // The same operator is on two types of numbers.
    val isOtherOperator = x.kind == CodeKind.OPERATOR && operator(x) != operator(y)
    // The names of the parameters of two functions.
    val isParameterName = x.kind == CodeKind.ARGUMENT && x.parent?.label != y.parent?.label
    return when {
        x.kind == CodeKind.TYPE -> Need.TYPE
        isCallable || isOtherOperator -> Need.FUNCTION
        isParameterName -> null
        else -> Need.IMPOSSIBLE
    }
}

/** A call that asks for its type arguments at run time. */
private val Node.isReified: Boolean
    get() = name == Code.REIFIED || kids.any { it.kind == CodeKind.TYPE && it.name == Code.REIFIED }

private fun operator(node: Node): String = node.name.substringBefore(' ')

/** What to call [x] and [y], with their classes when it is the same otherwise. */
private fun textsOf(x: Node?, y: Node?, text: (Node) -> String): Pair<String, String> {
    val short = x?.let(text).orEmpty() to y?.let(text).orEmpty()
    val isTold = x == null || y == null || short.first != short.second || '|' !in x.name
    return if (isTold) short else fullName(x.name) to fullName(y.name).ifEmpty { short.second }
}

private fun headText(node: Node): String = if (node.kind == CodeKind.OPERATOR) operator(node) else shortName(node.name)

/** What a property gives after a check is no parameter besides its value: the shared code has the check too. */
private fun withoutNarrowed(differences: Collection<Difference>): List<Difference> {
    val uses = differences.filter { (val need, val a) -> need == Need.FUNCTION && a?.kind == CodeKind.READ }
        .groupBy(::textsOf)
    val values = differences.filter { it.need == Need.VALUE }.map(::textsOf).filter { it in uses }
    return differences.mapNotNull { difference ->
        val texts = textsOf(difference)
        when {
            texts !in values -> difference
            difference.need != Need.VALUE -> null
            else -> difference.copy(sites = difference.sites + uses.getValue(texts).flatMap { it.sites })
        }
    }
}

private fun textsOf(difference: Difference): Pair<String, String> = difference.textA to difference.textB
