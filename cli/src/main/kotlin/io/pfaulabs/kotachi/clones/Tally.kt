package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.TreeMap
import java.util.TreeSet

/** What two pieces of code share so far, and where they differ. */
internal class Tally(private val twins: Twins, private val locals: Locals) {
    var size = 0
        private set
    var logic = 0
        private set
    val differences = ArrayList<Difference>()

    /** Locals from outside the compared code that stand for one another. */
    val inputs = LinkedHashSet<Pair<Int, Int>>()

    fun count(node: Node) {
        size += node.ownSize
        logic += node.ownLogic
    }

    operator fun plusAssign(other: Tally) {
        size += other.size
        logic += other.logic
        differences += other.differences
        inputs += other.inputs
    }

    /** The differences as parameters: one for each thing, however often it differs. */
    fun toShared(): Shared {
        val differences = TreeMap<String, Difference>()
        for (difference in this.differences) {
            differences.merge(difference.meaning, difference) { known, next ->
                if (known.need < next.need || next.isReified) next else known
            }
        }

        val ordered = differences.values.sortedWith(compareBy({ (it.a ?: it.b)?.index ?: -1 }, { it.meaning }))
        return Shared(size, logic, ordered, inputs, locals.bound)
    }

    /** Passes what the nodes themselves are about, with the code below them shared. */
    fun addHead(x: Node, y: Node) {
        val need = headNeed(x, y)
        when {
            need == Need.TYPE -> addType(x.name, y.name, isReified = x.parent?.kind !in CREATING)

            need != null -> {
                val meaning = "head|${x.label}|${y.label}"
                val [textX, textY] = listOf(::headText, ::longHeadText).map { it(x) to it(y) }
                    .let { texts -> texts.firstOrNull { (a, b) -> a != b } ?: texts.last() }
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
        differences += Difference(need, x, y, x?.source.orEmpty(), y?.source.orEmpty(), meaning)
    }

    fun addTypes(x: Node, y: Node) {
        val typeX = x.type
        val typeY = y.type
        val isKnown = typeX != null && typeY != null && typeX != typeY && !twins.areSame(typeX, typeY)
        // `null` is a value of any nullable type.
        if (isKnown && typeX != NULL_TYPE && typeY != NULL_TYPE) {
            addType(typeX, typeY)
        }
    }

    private fun addType(typeX: String, typeY: String, isReified: Boolean = false) {
        twins.nestedClass(typeX, typeY)?.let {
            addClass(it)
            return
        }

        val [partX, partY] = differingPart(typeX, typeY)
        // The nullable type does for both when the code on it is the same.
        val isNullability = partX.removeSuffix("?") == partY.removeSuffix("?") || "?" in setOf(partX, partY)
        if (!isNullability) {
            val meaning = "type|$partX|$partY"
            differences += Difference(Need.TYPE, null, null, shortType(partX), shortType(partY), meaning, isReified)
        }
    }
}

/** Their type arguments are mostly erased. */
private val CREATING = setOf(CodeKind.CALL, CodeKind.NEW, CodeKind.TYPE)

private val CALLABLE = TreeSet(setOf(CodeKind.CALL, CodeKind.NEW, CodeKind.GET, CodeKind.READ))

/** What it takes to pass the head of [x] and [y] by itself; null when it costs nothing. */
private fun headNeed(x: Node, y: Node): Need? = when {
    x.kind == CodeKind.TYPE -> Need.TYPE

    x.kind in CALLABLE && x.name.startsWith("?.") == y.name.startsWith("?.") -> Need.FUNCTION

    // The same operator is on two types of numbers.
    x.kind == CodeKind.OPERATOR && operator(x) != operator(y) -> Need.FUNCTION

    // The names of the parameters of two functions.
    x.kind == CodeKind.ARGUMENT && x.parent?.label != y.parent?.label -> null

    else -> Need.IMPOSSIBLE
}

private fun operator(node: Node): String = node.name.substringBefore(' ')

private fun longHeadText(node: Node): String = fullName(node.name)

private fun headText(node: Node): String = if (node.kind == CodeKind.OPERATOR) operator(node) else shortName(node.name)
