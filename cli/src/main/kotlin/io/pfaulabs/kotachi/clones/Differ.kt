package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.Code
import io.pfaulabs.kotachi.semantic.CodeKind

/** Tells what a shared function would take for the places where two copies differ. */
internal class Differ(private val twins: Twins, val locals: Locals) {
    /** Passes what the nodes themselves are about, with the code below them shared. */
    fun head(x: Node, y: Node): List<Difference> {
        val need = headNeed(x, y) ?: return emptyList()
        val [literalX, literalY] = listOf(x, y).map { it.parent?.takeIf { around -> CLASS_LITERAL in around.name } }
        return when {
            need != Need.TYPE -> {
                val [textX, textY] = textsOf(x, y, ::headText)
                val renamed = renamedClass(x.name, y.name)
                listOf(Difference(need, x, y, textX, textY, "head|${x.label}|${y.label}", renamed = renamed))
            }

            // `A::class` in `A` and `B::class` in `B` are two values.
            literalX != null && literalY != null -> listOf(
                Difference(
                    Need.VALUE,
                    literalX,
                    literalY,
                    literalX.source,
                    literalY.source,
                    "class|${x.name}|${y.name}",
                ),
            )

            else -> type(x.name, y.name, x.parent?.kind !in CREATING || x.parent?.isReified == true)
        }
    }

    fun member(x: Node, y: Node): List<Difference> {
        if (x.kind == CodeKind.THIS) {
            return emptyList()
        }

        val name = simpleName(x.name)
        return types(x, y) + Difference(Need.MEMBER, x, y, name, name, "member|$name")
    }

    /** Both use a class of their own by the name [nested]. */
    fun nestedClass(nested: String): Difference = Difference(Need.CLASS, null, null, nested, nested, "class|$nested")

    /** All of [x] in one copy and all of [y] in the other. */
    fun whole(x: Node, y: Node): List<Difference> {
        val need = locals.needOf(x, y)
        val [textX, textY] = textsOf(x, y, Node::source)
        val difference =
            Difference(need, x, y, textX, textY, wholeMeaning(listOf(x), listOf(y)), renamed = renamedClass(x, y))
        return if (need == Need.IMPOSSIBLE) listOf(difference) else types(x, y) + difference
    }

    /** Statements between two that go together; either list can be empty. */
    fun gap(itemsX: List<Node>, itemsY: List<Node>): Difference {
        val [outputsX, outputsY] = listOf(itemsX, itemsY).map { outputsOf(it) }
        val need = when {
            !locals.areFree(itemsX, itemsY) -> Need.IMPOSSIBLE

            outputsX.isEmpty() && outputsY.isEmpty() -> Need.STEP

            // Each copy gets one value in its own way.
            outputsX.size == 1 && outputsY.size == 1 -> Need.FUNCTION

            else -> Need.IMPOSSIBLE
        }
        if (need == Need.FUNCTION) {
            locals.bind(outputsX.single(), outputsY.single())
        }

        val [textX, textY] = listOf(itemsX, itemsY).map { items -> items.joinToString("; ") { it.source } }
        return Difference(
            need,
            itemsX.firstOrNull(),
            itemsY.firstOrNull(),
            textX,
            textY,
            wholeMeaning(itemsX, itemsY),
            sites = itemsX.mapTo(sortedSetOf()) { it.index },
            inlined = if (need == Need.IMPOSSIBLE && isOnlyNaming(itemsX + itemsY)) outputsX + outputsY else emptySet(),
        )
    }

    /** One copy does more with the value that both have: [outer] is the code around [inner]. */
    fun wrap(outer: Node, inner: Node, isFirst: Boolean): Difference {
        val need = locals.needOfWrap(outer, inner, isFirst)
        val text = outer.source.replaceFirst(inner.source, "").trim()
        val meaning = "wrap|$isFirst|$text"
        return if (isFirst) {
            Difference(need, outer, null, text, "", meaning)
        } else {
            Difference(need, null, outer, "", text, meaning)
        }
    }

    /** [areResults]: one function cannot give a null to those that never do. */
    fun types(x: Node, y: Node, areResults: Boolean = false): List<Difference> {
        val [typeX, typeY] = fromJava(x.type, y.type)
        val isKnown = typeX != null && typeY != null && typeX != typeY && !twins.areSame(typeX, typeY)
        // `null` is a value of any nullable type.
        val isDifferent = isKnown && typeX != NULL_TYPE && typeY != NULL_TYPE
        return if (isDifferent) type(typeX, typeY, x.isReified, areResults) else emptyList()
    }

    private fun type(typeX: String, typeY: String, isReified: Boolean, areResults: Boolean = false): List<Difference> {
        twins.nestedClass(typeX, typeY)?.let { return listOf(nestedClass(it)) }
        // `A` for `B` does for `A?` and `B?` too.
        val parts = differingParts(typeX, typeY).map { [x, y] ->
            if (x.endsWith("?") && y.endsWith("?")) x.dropLast(1) to y.dropLast(1) else x to y
        }
        return parts.distinct().filterNot { [x, y] -> twins.areSame(x, y) }.mapNotNull { [partX, partY] ->
            // The nullable type does for both when the code on it is the same.
            val isNullability = partX.removeSuffix("?") == partY.removeSuffix("?") || "?" in setOf(partX, partY)
            val meaning = "type|$partX|$partY"
            Difference(
                Need.TYPE,
                null,
                null,
                shortType(partX),
                shortType(partY),
                meaning,
                isReified,
                renamed = renamedClass(partX, partY),
            ).takeIf { areResults || !isNullability }
        }
    }
}

/** Every statement gives a name to a value, and there is no more to it. */
private fun isOnlyNaming(items: List<Node>): Boolean = items.distinctBy { it.tree }.size == 1 &&
    items.all { it.kind == CodeKind.LET && it.name == "val" && !it.jumpsOut() }

private fun outputsOf(items: List<Node>): Set<Int> =
    if (items.isEmpty()) emptySet() else outputs(Place(items.first(), items.last()))

private fun wholeMeaning(itemsX: List<Node>, itemsY: List<Node>): String =
    listOf(itemsX, itemsY).joinToString("|", "whole|") { items -> items.joinToString(",") { "${it.identity()}" } }

/** Their type arguments are mostly erased. */
private val CREATING = setOf(CodeKind.CALL, CodeKind.NEW, CodeKind.TYPE)

private const val CLASS_LITERAL = "CLASS_LITERAL"
private const val INVOKE = "Function1.invoke"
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
    // The type of what a lambda takes tells already.
    val isInvoke = x.kind == CodeKind.CALL && listOf(x, y).all { INVOKE in it.name }
    return when {
        x.kind == CodeKind.TYPE -> Need.TYPE
        isInvoke -> null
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
private fun textsOf(x: Node, y: Node, text: (Node) -> String): Pair<String, String> {
    val short = text(x) to text(y)
    val isTold = short.first != short.second || '|' !in x.name
    return if (isTold) short else fullName(x.name) to fullName(y.name).ifEmpty { short.second }
}

private fun headText(node: Node): String = if (node.kind == CodeKind.OPERATOR) operator(node) else shortName(node.name)
