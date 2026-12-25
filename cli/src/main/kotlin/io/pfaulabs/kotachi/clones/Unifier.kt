package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.Code
import io.pfaulabs.kotachi.semantic.CodeKind

/** Lines up code of [a] and [b] and collects what is left over. */
internal class Unifier(
    private val a: Tree,
    private val b: Tree,
    /** What the code returns early stays with each copy. */
    private val areGuards: Boolean = false,
) {
    private val twins = Twins(a, b)
    val alignment = Alignment(twins)
    private val locals = Locals()
    private val differ = Differ(twins, locals)
    private var tally = Tally(differ)

    /** What the code that was unified so far shares. */
    val shared: Shared get() = tally.toShared()

    /** Compares two functions as a whole. Which parameter stands for which shows in the bodies. */
    fun unifyFunctions(): Shared {
        tally.add(differ.types(a.root, b.root, areResults = true))
        unifyLists(a.statements, b.statements)
        return shared
    }

    fun unify(x: Node, y: Node) {
        val isObject = isSameObject(x, y) || areOwnObjects(x, y)
        when {
            isObject || (areGuards && x.kind == CodeKind.RETURN && y.kind == x.kind) -> tally.count(x)
            isNamedValue(x, y) -> unify(x.kids.first(), y)
            isNamedValue(y, x) -> unify(x, y.kids.first())
            x.kind == CodeKind.BLOCK || y.kind == CodeKind.BLOCK -> unifyBlocks(x, y)
            x.kind == CodeKind.WHEN && x.label == y.label -> unifyBranches(x, y)
            else -> unifyNodes(x, y, if (x.outline == y.outline) null else alignment.inner(x, y))
        }
    }

    /** What no parameter can carry by itself, a function that gives the whole value can. */
    private fun unifyNodes(x: Node, y: Node, inner: Inner?) {
        val isWhole = x.kind != y.kind || (x.kids.size != y.kids.size && !isCall(x, y))
        when {
            // One copy does something more with the value that both have.
            inner != null -> choose(x, y) {
                tally.add(listOf(differ.wrap(inner.outer, inner.inner, inner.isFirst)))
                unify(if (inner.isFirst) inner.inner else x, if (inner.isFirst) y else inner.inner)
            }

            isWhole -> tally.add(differ.whole(x, y))

            x.kind == CodeKind.BIND -> unifyBinds(x, y)

            x.kind == CodeKind.LOCAL -> unifyLocals(x, y)

            else -> choose(x, y) { unifyParts(x, y) }
        }
    }

    private fun unifyParts(x: Node, y: Node) {
        val nested = twins.nestedClass(x, y)
        val hasSameKids = x.kids.size == y.kids.size
        tally.add(
            when {
                isSameHead(x, y) && hasSameKids -> differ.types(x, y)
                twins.areMembers(x, y) -> differ.member(x, y)
                nested != null -> listOf(differ.nestedClass(nested))
                else -> differ.head(x, y)
            },
        )
        if (twins.areAlike(x, y)) {
            tally.count(x)
        }

        // The function that makes the call has the arguments that only one of them passes.
        if (hasSameKids) {
            x.kids.zip(y.kids).forEach { [kidX, kidY] -> unify(kidX, kidY) }
        } else {
            alignment.align(x.kids, y.kids).forEach { (val a, val b) -> unify(a, b) }
        }
    }

    /** The [parts] of [x] and [y] or else [whole], whichever saves more. */
    private fun choose(x: Node, y: Node, whole: List<Difference> = differ.whole(x, y), parts: () -> Unit) {
        val before = tally
        val ways = listOf(parts, { tally.add(whole) }).map { way ->
            tally = Tally(differ)
            way()
            tally
        }
        tally = before
        tally += ways.maxBy { it.gain() }
    }

    private fun unifyBinds(x: Node, y: Node) {
        val localX = x.local
        val localY = y.local
        if (localX != null && localY != null) {
            locals.bind(localX, localY)
        }

        if (x.label != y.label || x.kids.size != y.kids.size) {
            tally.add(listOf(Difference(Need.IMPOSSIBLE, x, y, x.source, y.source, "bind|${x.identity()}")))
        } else {
            tally.add(differ.types(x, y))
            x.kids.zip(y.kids).forEach { [kidX, kidY] -> unify(kidX, kidY) }
        }
    }

    private fun unifyLocals(x: Node, y: Node) {
        val localX = x.local
        val localY = y.local
        val isInput = localX != null && localY != null && locals.areOuter(localX, localY)
        if (isInput) {
            tally.addInput(x, y)
        }

        if (isInput || (localX != null && locals.bound[localX] == localY)) {
            tally.count(x)
            tally.add(differ.types(x, y))
        } else {
            tally.add(differ.whole(x, y))
        }
    }

    private fun unifyBlocks(x: Node, y: Node) {
        if (x.kind != y.kind && alignment.estimate(x, y) == 0) {
            tally.add(differ.whole(x, y))
        } else {
            // Blocks that do different things in one place are a function for each copy to pass.
            choose(x, y) { unifyLists(x.statements(), y.statements()) }
        }
    }

    private fun unifyBranches(x: Node, y: Node) {
        tally.count(x)
        tally.add(differ.types(x, y))
        val subjects = if (x.name.isEmpty()) 0 else 1
        x.kids.take(subjects).zip(y.kids).forEach { [subjectX, subjectY] -> unify(subjectX, subjectY) }
        unifyLists(x.kids.drop(subjects), y.kids.drop(subjects))
    }

    /** Statements of both copies, some of which only one may have. */
    fun unifyLists(itemsX: List<Node>, itemsY: List<Node>) {
        var nextX = 0
        var nextY = 0
        for ((val atX = atA, val atY = atB, val x = a, val y = b) in alignment.align(itemsX, itemsY)) {
            unifyRest(itemsX.subList(nextX, atX), itemsY.subList(nextY, atY))
            unify(x, y)
            nextX = atX + 1
            nextY = atY + 1
        }

        unifyRest(itemsX.drop(nextX), itemsY.drop(nextY))
    }

    /** Items between two that go together: one for one they are other values, and else steps of one copy. */
    private fun unifyRest(itemsX: List<Node>, itemsY: List<Node>) {
        when {
            itemsX.isEmpty() && itemsY.isEmpty() -> Unit

            itemsX.size != itemsY.size -> tally.add(listOf(differ.gap(itemsX, itemsY)))

            else -> choose(itemsX.first(), itemsY.first(), listOf(differ.gap(itemsX, itemsY))) {
                itemsX.zip(itemsY).forEach { [x, y] -> unify(x, y) }
            }
        }
    }
}

/** `isFirst = x` in one call and `x` in another of the same function. */
private fun isNamedValue(named: Node, value: Node): Boolean = named.kind == CodeKind.ARGUMENT &&
    value.kind != CodeKind.ARGUMENT && named.kids.size == 1 && named.parent?.label == value.parent?.label

/** An object is `this` in its own code, and its name where a member of it is imported. */
private fun isSameObject(x: Node, y: Node): Boolean =
    x.kind != y.kind && x.name == y.name && Code.UNNAMED !in x.name && OBJECT_KINDS.containsAll(listOf(x.kind, y.kind))

/** Each copy calls its own copy of one function, on the object that has it. */
private fun areOwnObjects(x: Node, y: Node): Boolean {
    val call = x.parent
    val isOwn = call?.kind == CodeKind.CALL && call.label == y.parent?.label && call.kids.first() === x
    val owner = call?.name.orEmpty().substringAfterLast('|').substringBefore('(').substringBeforeLast('.')
    val names = listOf(x, y).map { it.name.substringAfterLast('|') }
    return isOwn && names.distinct().size == 2 && owner in names && listOf(x, y).all { it.kind in OBJECT_KINDS }
}

private val OBJECT_KINDS = setOf(CodeKind.THIS, CodeKind.CONSTANT)
