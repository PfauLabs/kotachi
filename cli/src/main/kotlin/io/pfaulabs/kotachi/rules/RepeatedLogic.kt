package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.clones.Cluster
import io.pfaulabs.kotachi.clones.Difference
import io.pfaulabs.kotachi.clones.Family
import io.pfaulabs.kotachi.clones.Need
import io.pfaulabs.kotachi.clones.Node
import io.pfaulabs.kotachi.clones.Repeat
import io.pfaulabs.kotachi.clones.Tree
import io.pfaulabs.kotachi.clones.canExtendOne
import io.pfaulabs.kotachi.clones.candidates
import io.pfaulabs.kotachi.clones.findBlocks
import io.pfaulabs.kotachi.clones.findFamilies
import io.pfaulabs.kotachi.clones.findRepeat
import io.pfaulabs.kotachi.clones.params
import io.pfaulabs.kotachi.semantic.CodeKind
import io.pfaulabs.kotachi.semantic.Pos
import java.util.TreeSet

/** Code that was copied and then changed: look-alike functions, rewritten helpers and blocks that functions share. */
internal object RepeatedLogic : Rule {
    override val meta = RuleMeta(
        name = "repeated-logic",
        category = "Duplication",
        profile = Profile.EXPERIMENTAL,
        severity = Severity.WARNING,
        summary = "Functions that are the same but for a few places, and blocks or whole functions written out again.",
        fix = "write the shared code once, with a parameter for each difference, and call it from each place",
    )

    /** The expressions of a helper that is worth a call, and how many of them do something. */
    private const val MIN_NEAR = 8
    private const val MIN_NEAR_LOGIC = 2
    private const val MIN_FAR = 12
    private const val MIN_FAR_LOGIC = 4

    /** What a call has to save, for each argument and for the call itself. */
    private const val PER_ARGUMENT = 2
    private const val PER_CALL = 4
    private const val MIN_IN_OTHER_MODULE = 30
    private val DISPATCHED = setOf("override", "operator")

    override fun check(program: Program): List<Finding> {
        val code = program.sharedCode
        // One function speaks for its exact copies, which `semantic-clone` reports.
        val copies = SemanticClone.copies(program).mapTo(TreeSet()) { it.second }
        val pairs = candidates(code.trees.filter { it !in copies }).filter { [a, b] -> code.canShare(listOf(a, b)) }
        val repeats = repeats(program, pairs)
        val explained = repeats.filter { it.host.root.size <= it.size * 2 }.mapTo(TreeSet()) { it.host }
        val rest = pairs.filter { [a, b] ->
            a !in explained && b !in explained && repeats.none { setOf(it.host, it.helper) == setOf(a, b) }
        }
        val families = findFamilies(rest, code::canShare)
            .filter { isWorthAPlace(program, it.trees, it.shared) }
        val inFamilies = families.flatMapTo(TreeSet()) { family -> family.others.map { it.tree } }
        val blocks = findBlocks(rest.filter { [a, b] -> a !in inFamilies && b !in inFamilies }, code::canShare)
            .filter { cluster -> isWorthAPlace(program, cluster.places.map { it.tree }, cluster.best.shared.size) }
        return buildList {
            repeats.groupBy { it.helper }.values.mapTo(this) { ofRepeats(program, it) }
            families.mapTo(this) { ofFamily(program, it) }
            blocks.mapTo(this) { ofBlocks(program, it) }
        }
    }

    private fun repeats(program: Program, pairs: List<Pair<Tree, Tree>>): List<Repeat> {
        val hosts = TreeSet<Tree>()
        return pairs.mapNotNull { [a, b] ->
            listOf(a to b, b to a).firstNotNullOfOrNull { [host, helper] ->
                if (helper in hosts || !canCall(program, host, helper)) {
                    null
                } else {
                    findRepeat(host, helper)?.takeIf { isWorthIt(it) }?.also { hosts += host }
                }
            }
        }
    }

    /** Public code in one more module takes more than a few lines to be worth it. */
    private fun isWorthAPlace(program: Program, trees: List<Tree>, size: Int): Boolean =
        size >= MIN_IN_OTHER_MODULE || !program.modules.needsOtherModule(trees)

    /** A short helper is only worth a call when it is close by. */
    private fun isWorthIt(repeat: Repeat): Boolean {
        val isNear = repeat.host.decl.pos.file == repeat.helper.decl.pos.file
        val isEnough = if (isNear) {
            repeat.size >= MIN_NEAR && repeat.logic >= MIN_NEAR_LOGIC
        } else {
            repeat.size >= MIN_FAR && repeat.logic >= MIN_FAR_LOGIC
        }
        return isEnough && repeat.size >= repeat.arguments.size * PER_ARGUMENT + PER_CALL
    }

    private fun canCall(program: Program, host: Tree, helper: Tree): Boolean {
        val decl = helper.decl
        val isInside = program.ancestors(host.decl).any { it.key == decl.parent }
        val usesInstance = helper.nodes.any { it.kind == CodeKind.THIS && it.name == helper.owner?.key }
        // An extension in a class takes the class and the receiver: a call from elsewhere names only one.
        val isExtension = decl.parent != null && helper.params.any { it.name == "receiver" }
        val isReachable = if (program.needsInstance(decl)) {
            host.decl.parent == decl.parent || (usesInstance && !isExtension)
        } else {
            isInside || !isExtension
        }
        return isReachable && decl.modality == "final" && decl.flags.none { it in DISPATCHED } &&
            decl.unit in program.modules.visible(host.decl.unit)
    }
}

/** Longer code in a message is cut. */
private const val MAX_TEXT = 40
private const val MAX_EVIDENCE = 8

private fun ofRepeats(program: Program, repeats: List<Repeat>): Finding {
    val first = repeats.first()
    val [host, helper] = program.namesOf(listOf(first.host.decl, first.helper.decl))
    val call = first.arguments.filterKeys { it != "this" }.map { "${it.key} = ${short(it.value)}" }
    val receiver = first.arguments["this"]?.takeIf { it != "this" }?.let { "${short(it)}." }.orEmpty()
    val owner = program.parentOf(first.helper.decl)?.takeIf { !program.needsInstance(first.helper.decl) }
    val isInside = program.ancestors(first.host.decl).any { it.key == owner?.key || it.key == owner?.parent }
    val name = if (owner == null || isInside) first.helper.decl.name else program.displayName(first.helper.decl)
    val visibility = " (make it visible there first)".takeIf {
        !program.canName(first.host.decl, first.helper.decl)
    }.orEmpty()
    val others = if (repeats.size > 1) " and ${plural(repeats.size - 1, "more function")}" else ""
    return finding(
        key = "${first.host.decl.key}|repeat:${first.helper.decl.key}",
        pos = first.place.pos,
        message = "$host$others ${if (repeats.size > 1) "write" else "writes"} out what $helper does",
        evidence = listOf("$helper at ${first.helper.decl.pos} has the same ${first.size} expressions") +
            repeats.drop(1).map { "so does `${program.displayName(it.host.decl)}` at ${it.place.pos}" },
        fix = "call `$receiver$name(${call.joinToString(", ")})`$visibility",
    )
}

private fun ofFamily(program: Program, family: Family): Finding {
    val places = family.differences.params
    val same = when {
        places.isEmpty() && family.differences.any { it.need == Need.MEMBER } ->
            "do the same with the members of their classes"

        places.isEmpty() -> "do the same"

        else -> "are the same code but for ${plural(places.size, "place")}"
    }
    return finding(
        key = "${family.center.decl.key}|family:${family.trees.map { it.decl.key }.sorted().take(2)}",
        pos = family.center.decl.pos,
        message = "${listed(program.namesOf(family.trees.map { it.decl }))} $same",
        evidence = listOf("they share ${family.shared} of ${family.center.root.size} expressions") +
            family.others.map { member ->
                val differences = member.differences.params.map { differenceOf(it) }
                "`${program.displayName(member.tree.decl)}` at ${member.tree.decl.pos} " +
                    if (differences.isEmpty()) "has the same body" else "has ${listed(differences)}"
            },
        fix = "write the code once, ${home(program, family.trees.map { it.nodes }, family.differences)}" +
            "${taking(family.differences)}, and call it from each",
    )
}

private fun ofBlocks(program: Program, cluster: Cluster): Finding {
    val best = cluster.best
    val names = program.namesOf(cluster.places.map { it.tree.decl }.distinct())
    val verb = if (names.size == 1) "repeats" else "share"
    val inputs = best.shared.inputs.map { best.a.tree.localName(it.first) }.distinct()
    val takes = if (inputs.isEmpty()) "" else " that takes ${inputs.joinToString(", ") { "`$it`" }}"
    val gives = best.output?.let { " and returns `$it`" } ?: if (best.givesResult) " and returns the result" else ""
    val pos = best.a.pos
    return finding(
        key = "${best.a.tree.decl.key}|block:${cluster.places.map { it.tree.decl.key }.sorted().take(2)}",
        pos = pos,
        message = "${listed(names)} $verb a block of ${best.shared.size} expressions",
        evidence = listOf("lines ${pos.line}-${pos.endLine} of ${pos.file}") +
            (listOf(best) + cluster.others).map { run ->
                val differences = run.shared.differences.params.map { differenceOf(it) }
                "the same at ${run.b.pos}" +
                    if (differences.isEmpty()) "" else ", with ${listed(differences)}"
            },
        fix =
        "move it into a function ${home(program, cluster.places.map { it.nodes }, cluster.differences)}$takes$gives" +
            taking(cluster.differences),
    )
}

private fun finding(key: String, pos: Pos, message: String, evidence: List<String>, fix: String): Finding = Finding(
    rule = RepeatedLogic.meta,
    key = key,
    message = message,
    pos = pos,
    evidence = evidence.take(MAX_EVIDENCE) +
        listOfNotNull("and ${evidence.size - MAX_EVIDENCE} more".takeIf { evidence.size > MAX_EVIDENCE }),
    fix = fix,
    legitIf = "they are alike by chance and will change for different reasons; " +
        "then say so with `// kotachi-ignore[repeated-logic]: <why they will differ>`",
)

/** Where the shared [code] goes: into a class of its own, or the one that has its members, when it uses `this`. */
private fun home(program: Program, code: List<List<Node>>, differences: List<Difference>): String {
    val classes = differences.filter { it.need == Need.CLASS }.map { "`${it.textA}`" }
    val withClasses = if (classes.isEmpty()) "" else ", with one ${listed(classes)} for all"
    val trees = code.map { it.first().tree }.distinct()
    val owners = trees.mapNotNull { program.parentOf(it.decl) }.distinct()
    val usesInstance = code.any { nodes -> nodes.any { it.kind == CodeKind.THIS && it.name == it.tree.owner?.key } }
    val hasMembers = differences.any { it.need == Need.MEMBER }
    // Without members of the same names, all that the copies share of `this` is what they inherit.
    val isInherited = usesInstance && trees.all { it.owner?.base != null } && canExtendOne(trees)
    val needsClass = hasMembers || isInherited
    if (owners.size < 2 || !needsClass) {
        return (program.sharedCode.home(trees) ?: "where all can see it") + withClasses
    }

    val members = differences.filter { it.need == Need.MEMBER }.map { "`${it.textA}`" }
    val withMembers = if (members.isEmpty()) "" else ", with ${listed(members)} as its members"
    // Other classes that extend the base may have members of these names.
    val base = program.sharedCode.commonBase(owners)?.takeIf { members.isEmpty() }
        ?.let { "`${program.displayName(it)}`" }
        ?: "a class that ${listed(owners.map { "`${program.displayName(it)}`" })} extend"
    return "in $base$withMembers$withClasses"
}

private fun differenceOf(difference: Difference): String = when {
    difference.a == null && difference.need != Need.TYPE -> "`${short(difference.textB)}` in addition"
    difference.b == null && difference.need != Need.TYPE -> "no `${short(difference.textA)}`"
    else -> shortPair(difference.textA, difference.textB).let { [a, b] -> "`$b` for `$a`" }
}

private fun taking(params: List<Difference>): String {
    val texts = params.params.map { param ->
        val what = short(param.textA.ifEmpty { param.textB })
        when (param.need) {
            Need.VALUE -> "`$what` (`${param.type}`)"
            Need.TYPE -> if (param.isReified) "the type `$what` (`reified`)" else "the type `$what`"
            Need.FUNCTION -> "a function for `$what`"
            Need.STEP, Need.MEMBER, Need.CLASS, Need.IMPOSSIBLE -> "an optional step for `$what`"
        }
    }
    return if (texts.isEmpty()) "" else ", taking ${listed(texts)}"
}

/** Two long texts from where they differ. */
private fun shortPair(a: String, b: String): Pair<String, String> {
    val same = a.commonPrefixWith(b).length
    val from = if (short(a) == short(b)) (same - MAX_TEXT / 2).coerceAtLeast(0) else 0
    val mark = if (from > 0) "…" else ""
    return short(mark + a.drop(from)) to short(mark + b.drop(from))
}

private fun short(text: String): String = if (text.length <= MAX_TEXT) text else text.take(MAX_TEXT - 1) + "…"
