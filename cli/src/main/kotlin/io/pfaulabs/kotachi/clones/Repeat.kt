package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import java.util.TreeMap

/** Code of [host] that does what the function [helper] does. */
internal class Repeat(
    val host: Tree,
    val helper: Tree,
    val place: Place,
    /** What a call would pass, by the parameter's name; `this` for the receiver. */
    val arguments: Map<String, String>,
    val size: Int,
    val logic: Int,
)

/** The first place in [host] with the body of [helper], with any code where the helper uses a parameter. */
internal fun findRepeat(host: Tree, helper: Tree): Repeat? {
    val last = helper.statements.lastOrNull()
    val result = if (last?.kind == CodeKind.RETURN) last.kids.singleOrNull() else null
    val isComplete = result != null || helper.root.type == "kotlin.Unit"
    if (last == null || !isComplete || !canAccept(host, helper)) {
        return null
    }

    // `return x` after the statements that made `x`: the host goes on with an `x` of its own.
    val made = result?.local?.takeIf { result.kind == CodeKind.LOCAL && helper.isBoundIn(it, 0..<last.index) }
    val givesValue = result != null && made == null
    val body = helper.statements.dropLast(1) + listOfNotNull((result ?: last).takeIf { made == null })
    val places = if (body.size == 1) expressions(host, body.single()) else sequences(host, body, givesValue)
    // An early `return` of the helper can only stand for one of the host.
    val canLeave = body.any { it.jumpsOut() }
    return places.firstNotNullOfOrNull { code ->
        val match = Match(host, helper, code.place)
        match.takeIf { !canLeave || endsAlike(code.place, helper) }?.of(code.nodes.zip(body), givesValue, made)
    }
}

/** The compiler accepts the host's types for those of the helper. */
private fun canAccept(host: Tree, helper: Tree): Boolean {
    // Its calls of itself are other calls in the host, and the host's types may not be what the bounds ask for.
    val isReified = "reified" in helper.typeParameters && host.typeParameters.isNotEmpty()
    val isFree = !isReified && helper.typeParameters.replace(FREE, "").isEmpty()
    val isBound = !isFree && helper.typeParameters != host.typeParameters
    return !isBound && !helper.nodes.isTied()
}

/** Code of a host that may stand for the body of a helper. */
private class Found(val nodes: List<Node>, val place: Place)

private fun expressions(host: Tree, value: Node): List<Found> = host.nodes.drop(1)
    .filter { it.label == value.label }
    .map { Found(listOf(it), Place(it, it)) }

private fun sequences(host: Tree, body: List<Node>, givesValue: Boolean): List<Found> =
    statementLists(host).flatMap { it.windowed(body.size) }.mapNotNull { items ->
        val value = if (givesValue) resultOf(items.last()) else items.last()
        val nodes = items.dropLast(1) + listOfNotNull(value)
        val isAlike = nodes.size == body.size && nodes.zip(body).all { [x, y] -> x.label == y.label }
        if (isAlike) Found(nodes, Place(items.first(), items.last())) else null
    }

/** The value in a statement: all of it, or what it returns or names. */
private fun resultOf(statement: Node): Node? =
    if (statement.kind in setOf(CodeKind.RETURN, CodeKind.YIELD, CodeKind.LET)) {
        statement.kids.firstOrNull()
    } else {
        statement
    }

private fun endsAlike(place: Place, helper: Tree): Boolean = place.last == place.tree.statements.last() &&
    isResultOf(helper.root.type, place.tree.root.type, TreeMap())

/** Type parameters that can be any type. */
private val FREE = Regex("<(reified )?> ?")

/** The nodes whose first child does not run once and before the rest. */
private val LATE = setOf(CodeKind.LAMBDA, CodeKind.LOOP, CodeKind.OTHER)

/** One attempt to read the code at [place] as the body of [helper]. */
private class Match(private val host: Tree, private val helper: Tree, private val place: Place) {
    /** What the host has for each parameter of the helper; -1 is the instance it is called on. */
    private val given = TreeMap<Int, Node>()

    /** What each type parameter of the helper is. */
    private val types = TreeMap<String, String>()

    /** Locals of the helper by those of the host. */
    private val locals = TreeMap<Int, Int>()

    /** [made] is the local of the helper that it returns, when the host has the statements and no `return`. */
    fun of(pairs: List<Pair<Node, Node>>, givesValue: Boolean, made: Int?): Repeat? {
        val isAlike = pairs.all { [at, own] -> matches(at, own) } &&
            (if (givesValue) isResultOf(helper.root.type, pairs.last().first.type, types) else !givesValue(place))
        val isComplete = helper.params.all { it.local in given || it.kids.isNotEmpty() }
        val isCallable = isAlike && isComplete && passesInOrder() && runsInContext()
        val arguments = if (isCallable && !isUsedAfter(givesValue, made) && !narrows(place)) arguments() else null
        if (arguments == null) {
            return null
        }

        val size = pairs.sumOf { it.first.size } - given.values.sumOf { it.size }
        return Repeat(host, helper, place, arguments, size, pairs.sumOf { it.second.logic })
    }

    /** What the call passes, by name; null when it takes two receivers. */
    private fun arguments(): Map<String, String>? {
        val arguments = TreeMap<String, String>()
        given.filterKeys { it != INSTANCE }.forEach { [param, node] ->
            val name = helper.localName(param)
            arguments[name] = if (name == "this") receiverText(node) else node.source
        }
        // A call names one receiver: of an extension in a class, the class is the caller's own.
        val instance = given[INSTANCE]
        if (instance != null && "this" in arguments && instance.kind != CodeKind.THIS) {
            return null
        }

        instance?.let { arguments.putIfAbsent("this", receiverText(it)) }
        return arguments
    }

    private fun matches(at: Node, own: Node): Boolean {
        val binder = helper.binder(own.local)
        return when {
            own.kind == CodeKind.LOCAL && binder in helper.params -> isGivenAs(at, own, binder)

            // The instance of a class around the helper's own is no receiver of a call.
            own.kind == CodeKind.THIS && own.name != helper.owner?.key -> at.label == own.label

            own.kind == CodeKind.THIS -> (at.label == own.label || (at.type != null && at.type == own.type)) &&
                isGiven(at, INSTANCE)

            at.kind == CodeKind.LOCAL -> own.kind == CodeKind.LOCAL && locals[at.local] == own.local

            else -> isSameNode(at, own) && at.kids.zip(own.kids).all { [kid, ownKid] -> matches(kid, ownKid) }
        }
    }

    private fun isGivenAs(at: Node, own: Node, binder: Node?): Boolean =
        isPassedAs(at.type, binder?.type, types) && canInline(at, binder) && isGiven(at, own.local ?: INSTANCE)

    private fun isSameNode(at: Node, own: Node): Boolean {
        val local = at.local
        val ownLocal = own.local
        if (own.kind == CodeKind.BIND && local != null && ownLocal != null) {
            locals[local] = ownLocal
        }

        val hasType = own.kind == CodeKind.BIND || '$' in own.type.orEmpty() || at.type == own.type
        return at.label == own.label && at.kids.size == own.kids.size && hasType
    }

    /** The first use of a parameter tells what the host passes; the others have to be the same value. */
    private fun isGiven(at: Node, param: Int): Boolean {
        val known = given.putIfAbsent(param, at) ?: return true
        return at.isFixed && at.identity() == known.identity()
    }

    /** The call evaluates its arguments first: only what comes first in the code anyway can have an effect. */
    private fun passesInOrder(): Boolean {
        val inner = locals.keys
        val leading = generateSequence(place.first) { it.kids.firstOrNull().takeIf { _ -> it.kind !in LATE } }
            .firstOrNull { it in given.values }
        return given.values.all { node ->
            (node == leading || node.isFixed) && !node.jumpsOut() && node.outerLocals().none { it in inner }
        }
    }

    /** A `suspend` or composable helper is called where that is allowed: not in a lambda that runs later. */
    private fun runsInContext(): Boolean = host.context.containsAll(helper.context) &&
        place.first.ancestors.filter { it.kind == CodeKind.LAMBDA }.all { lambda ->
            runsNow(lambda) || helper.context.all { it in lambda.name || it in lambda.type.orEmpty() }
        }

    /** The host can only call a lambda that it inlines, or pass it where it is inlined the same way. */
    private fun canInline(at: Node, binder: Node?): Boolean {
        val passed = host.params.find { it.local == at.local }?.takeIf { at.kind == CodeKind.LOCAL }
        val isInlined = passed?.type?.contains("->") == true && host.isInline && passed.name != "noinline"
        return !isInlined || (helper.isInline && binder?.name == passed.name)
    }

    /** The host needs a local of the repeated code later. */
    private fun isUsedAfter(givesValue: Boolean, made: Int?): Boolean {
        val end = if (givesValue && place.last.kind == CodeKind.LET) place.last.index else place.end
        return place.after.any { node ->
            node.kind == CodeKind.LOCAL && host.isBoundIn(node.local, place.first.index..<end) &&
                (made == null || locals[node.local] != made)
        }
    }

    private companion object {
        const val INSTANCE = -1
    }
}

/** Kinds of code that a `.` can follow as it is. */
private val ATOMS = setOf(CodeKind.LOCAL, CodeKind.THIS, CodeKind.CONSTANT, CodeKind.GET, CodeKind.READ, CodeKind.NEW)

/** The code of [node] before a `.`: `(a + b)`. */
private fun receiverText(node: Node): String {
    val isCall = node.kind == CodeKind.CALL && ' ' !in node.source.substringBefore('(').substringBefore('{').trim()
    val isText = node.kind == CodeKind.TEMPLATE || node.source.startsWith('"')
    return if (node.kind in ATOMS || isCall || isText) node.source else "(${node.source})"
}
