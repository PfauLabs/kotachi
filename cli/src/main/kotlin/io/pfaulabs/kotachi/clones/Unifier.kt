package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.Code
import io.pfaulabs.kotachi.semantic.CodeKind

/** Lines up code of [a] and [b] and collects what is left over. */
internal class Unifier(private val a: Tree, private val b: Tree) {
    private val twins = Twins(a, b)
    val alignment = Alignment(twins)
    private val locals = Locals()
    private var tally = Tally(twins, locals)

    /** What the code that was unified so far shares. */
    val shared: Shared get() = tally.toShared()

    /** Compares two functions as a whole. Which parameter stands for which shows in the bodies. */
    fun unifyFunctions(): Shared {
        tally.addTypes(a.root, b.root, areResults = true)
        unifyLists(a.statements, b.statements)
        return shared
    }

    fun unify(x: Node, y: Node) {
        when {
            x.kind == CodeKind.BLOCK || y.kind == CodeKind.BLOCK -> unifyBlocks(x, y)
            isSameObject(x, y) -> tally.count(x)
            x.kind != y.kind -> tally.addWhole(x, y)
            x.kind == CodeKind.BIND -> unifyBinds(x, y)
            x.kind == CodeKind.LOCAL -> unifyLocals(x, y)
            x.kind == CodeKind.WHEN && x.label == y.label -> unifyBranches(x, y)
            x.kids.size != y.kids.size -> tally.addWhole(x, y)
            else -> unifyAlike(x, y)
        }
    }

    /** Nodes of one kind with as many children. */
    private fun unifyAlike(x: Node, y: Node) {
        val nested = twins.nestedClass(x, y)
        val parts = attempt {
            when {
                isSameHead(x, y) -> {
                    tally.count(x)
                    tally.addTypes(x, y)
                }

                twins.areMembers(x, y) -> {
                    tally.count(x)
                    tally.addMember(x, y)
                }

                nested != null -> {
                    tally.count(x)
                    tally.addClass(nested)
                }

                else -> tally.addHead(x, y)
            }
            unifyKids(x, y)
        }
        // What no parameter can carry by itself, a function that gives the whole value can.
        val isStuck = parts.differences.any { it.need == Need.IMPOSSIBLE }
        val whole = if (isStuck || !twins.areAlike(x, y)) attempt { tally.addWhole(x, y) } else null
        tally += whole?.takeIf { it.differences.totalCost() < parts.differences.totalCost() } ?: parts
    }

    private fun attempt(action: () -> Unit): Tally {
        val before = tally
        tally = Tally(twins, locals)
        action()
        return tally.also { tally = before }
    }

    private fun unifyKids(x: Node, y: Node) = x.kids.zip(y.kids).forEach { [kidX, kidY] -> unify(kidX, kidY) }

    private fun unifyBinds(x: Node, y: Node) {
        val localX = x.local
        val localY = y.local
        if (localX != null && localY != null) {
            locals.bind(localX, localY)
        }

        if (x.label != y.label || x.kids.size != y.kids.size) {
            tally.add(Need.IMPOSSIBLE, x, y)
        } else {
            tally.addTypes(x, y)
            unifyKids(x, y)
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
            tally.addTypes(x, y)
        } else {
            tally.addWhole(x, y)
        }
    }

    private fun unifyBlocks(x: Node, y: Node) {
        if (x.kind != y.kind && alignment.estimate(x, y) == 0) {
            tally.addWhole(x, y)
        } else {
            unifyLists(x.statements(), y.statements())
        }
    }

    private fun unifyBranches(x: Node, y: Node) {
        tally.count(x)
        tally.addTypes(x, y)
        val subjects = if (x.name.isEmpty()) 0 else 1
        x.kids.take(subjects).zip(y.kids).forEach { [subjectX, subjectY] -> unify(subjectX, subjectY) }
        unifyLists(x.kids.drop(subjects), y.kids.drop(subjects))
    }

    private fun unifyLists(itemsX: List<Node>, itemsY: List<Node>) {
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
        if (itemsX.size == itemsY.size) {
            itemsX.zip(itemsY).forEach { [x, y] -> unify(x, y) }
        } else {
            itemsX.forEach { tally.add(locals.needOfStep(it, null), it, null) }
            itemsY.forEach { tally.add(locals.needOfStep(null, it), null, it) }
        }
    }
}

/** An object is `this` in its own code, and its name where a member of it is imported. */
private fun isSameObject(x: Node, y: Node): Boolean =
    x.kind != y.kind && x.name == y.name && Code.UNNAMED !in x.name && OBJECT_KINDS.containsAll(listOf(x.kind, y.kind))

private val OBJECT_KINDS = setOf(CodeKind.THIS, CodeKind.CONSTANT)
